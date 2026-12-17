package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportCommentDraftVO;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportGenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.entity.LearningRecord;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.learning.mapper.LearningRecordMapper;
import com.pzhu.eduadmin.modules.learning.mapper.StudentGrowthReportMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 阶段成长报告服务实现（V21）。
 *
 * <p>关键约束：</p>
 * <ul>
 *   <li>软删唯一键复用：uk_student_period 不含 is_deleted，生成前先查含删除行，
 *       存在则恢复（is_deleted=0）再更新，无则 insert，DuplicateKeyException 兜底；</li>
 *   <li>重算不覆盖总评：CAS 更新只写 stats_json/version/status/published_at，
 *       绝不写 teacher_comment 与 teacher_id；</li>
 *   <li>作业 score 三分类：纯数字、等级（A+/A/A-/B+/B/B-/C/D）、其他文字，
 *       禁止把等级/文字强转数字。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GrowthReportServiceImpl implements GrowthReportService {

    private static final Pattern NUMERIC_SCORE = Pattern.compile("^\\d{1,3}(\\.\\d+)?$");
    private static final Map<String, Integer> GRADE_SCORES = Map.ofEntries(
            Map.entry("A+", 95), Map.entry("A", 90), Map.entry("A-", 85),
            Map.entry("B+", 82), Map.entry("B", 78), Map.entry("B-", 75),
            Map.entry("C", 70), Map.entry("D", 60),
            // V43：作业批改实际常存中文评级，需纳入折算，避免被计入 otherCount 排除出平均分
            Map.entry("优秀", 95), Map.entry("良好", 85), Map.entry("合格", 70),
            Map.entry("待改进", 60), Map.entry("不合格", 50));
    private static final int STATUS_DRAFT = 1;
    private static final int STATUS_PUBLISHED = 2;
    private static final int MAX_TREND_SAMPLES = 50;

    private final StudentGrowthReportMapper reportMapper;
    private final AttendanceMapper attendanceMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final LessonFlowMapper lessonFlowMapper;
    private final ExamSignupMapper examSignupMapper;
    private final LearningRecordMapper learningRecordMapper;
    private final HomeworkMapper homeworkMapper;
    private final HomeworkSubmissionMapper homeworkSubmissionMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final StudentMapper studentMapper;
    private final ObjectMapper objectMapper;
    private final OperationLogService operationLogService;

    /** INC-135/136：撤回发布与总评修订需通知家长（可选依赖，单测手工构造时为 null 则跳过）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.ParentNotifyService parentNotifyService;

    // ==================== 生成 / 重算 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentGrowthReport generate(GrowthReportGenerateRequest request, Long teacherId) {
        validatePeriod(request);
        Student student = studentMapper.selectById(request.getStudentId());
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        String statsJson = serializeStats(computeStats(request.getStudentId(),
                request.getPeriodStart(), request.getPeriodEnd()));

        StudentGrowthReport existing = reportMapper.selectByPeriodIncludeDeleted(
                request.getStudentId(), request.getPeriodType(), request.getPeriodStart());
        if (existing == null) {
            StudentGrowthReport report = new StudentGrowthReport();
            report.setStudentId(request.getStudentId());
            report.setPeriodType(request.getPeriodType());
            report.setPeriodStart(request.getPeriodStart());
            report.setPeriodEnd(request.getPeriodEnd());
            report.setStatsJson(statsJson);
            report.setTeacherId(teacherId);
            report.setStatus(STATUS_DRAFT);
            report.setVersion(1);
            try {
                reportMapper.insert(report);
                StudentGrowthReport created = reportMapper.selectById(report.getId());
                fillDisplayNames(List.of(created));
                return created;
            } catch (DuplicateKeyException e) {
                // 并发生成：回读已存在行（含逻辑删除），按重算路径处理
                existing = reportMapper.selectByPeriodIncludeDeleted(
                        request.getStudentId(), request.getPeriodType(), request.getPeriodStart());
                if (existing == null) {
                    throw new BusinessException(409, "报告生成冲突，请刷新后重试");
                }
            }
        }

        // 软删行：先恢复唯一键占用，再走 CAS 更新（保留原 teacher_comment/teacher_id）
        if (Integer.valueOf(1).equals(existing.getIsDeleted())) {
            reportMapper.restoreDeleted(existing.getId());
            existing.setIsDeleted(0);
        }
        // INC-135：已发布报告不能被「生成/重算」动作静默撤回。
        // 原实现在 casUpdateStats 里无条件 set(status=DRAFT)+set(publishedAt=null)，
        // 教师点一次「重新生成」就把家长已经在看的报告变回草稿（家长端列表直接消失），
        // 且总评与统计被覆盖、没有任何提示与留痕。撤回必须走显式 revokePublish。
        assertNotPublishedForRegenerate(existing);
        int expectedVersion = existing.getVersion() != null ? existing.getVersion() : 1;
        if (!casUpdateStats(existing.getId(), expectedVersion, statsJson, request.getPeriodEnd())) {
            throw new BusinessException(409, "报告统计已被其他人更新，请刷新后重试");
        }
        StudentGrowthReport saved = reportMapper.selectById(existing.getId());
        fillDisplayNames(List.of(saved));
        return saved;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentGrowthReport regenerate(Long id, Integer expectedVersion) {
        StudentGrowthReport report = requireReport(id);
        if (expectedVersion == null) {
            throw new BusinessException(400, "版本号不能为空");
        }
        assertNotPublishedForRegenerate(report);
        String statsJson = serializeStats(computeStats(report.getStudentId(),
                report.getPeriodStart(), report.getPeriodEnd()));
        if (!casUpdateStats(id, expectedVersion, statsJson, report.getPeriodEnd())) {
            throw new BusinessException(409, "报告统计已被其他人更新，请刷新后重试");
        }
        StudentGrowthReport saved = reportMapper.selectById(id);
        fillDisplayNames(List.of(saved));
        return saved;
    }

    /** INC-135：已发布报告需先显式撤回发布，才允许重算统计。 */
    private void assertNotPublishedForRegenerate(StudentGrowthReport report) {
        if (report != null && Integer.valueOf(STATUS_PUBLISHED).equals(report.getStatus())) {
            throw new BusinessException(409, "该报告已发布，重算会撤回家长可见版本；"
                    + "请先在报告详情里执行「撤回发布」并填写原因，再重新生成");
        }
    }

    /**
     * INC-135：显式撤回发布。已发布(2) → 草稿(1)，version+1，必填原因并写严格审计日志。
     * 家长端「成长报告」列表只查已发布，因此撤回后该报告即刻不可见，需同步通知家长。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentGrowthReport revokePublish(Long id, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(400, "撤回发布必须填写原因");
        }
        StudentGrowthReport report = requireReport(id);
        if (Integer.valueOf(STATUS_DRAFT).equals(report.getStatus())) {
            return report; // 幂等
        }
        int updated = reportMapper.update(null, new LambdaUpdateWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getId, id)
                .eq(StudentGrowthReport::getStatus, STATUS_PUBLISHED)
                .set(StudentGrowthReport::getStatus, STATUS_DRAFT)
                .set(StudentGrowthReport::getPublishedAt, null)
                .setSql("version = version + 1"));
        if (updated == 0) {
            throw new BusinessException(409, "报告状态已变更，请刷新后重试");
        }
        StudentGrowthReport saved = reportMapper.selectById(id);
        fillDisplayNames(List.of(saved));
        try {
            operationLogService.logStrict("成长报告", "撤回发布（报告id=" + id
                    + "，学员=" + (saved != null ? saved.getStudentName() : "")
                    + "，原因=" + reason.trim() + "）", "GROWTH_REPORT", id);
        } catch (Exception e) {
            log.warn("成长报告撤回发布日志写入失败: {}", e.getMessage());
        }
        if (parentNotifyService != null && saved != null) {
            com.pzhu.eduadmin.common.AfterCommitNotifier.run(() -> {
                try {
                    parentNotifyService.notifyGrowthReportRevoked(saved, reason.trim());
                } catch (Exception e) {
                    log.warn("成长报告撤回通知失败: id={}", id, e);
                }
            });
        }
        return saved;
    }

    /** 只更新统计快照、周期结束日、版本、状态与发布时间；teacher_comment / teacher_id 绝不参与 SET */
    private boolean casUpdateStats(Long id, int expectedVersion, String statsJson, LocalDate periodEnd) {
        // INC-135：条件里锁死 status=DRAFT，已发布行不可能被重算动作改写（调用方另有前置 409）
        LambdaUpdateWrapper<StudentGrowthReport> update = new LambdaUpdateWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getId, id)
                .eq(StudentGrowthReport::getVersion, expectedVersion)
                .eq(StudentGrowthReport::getStatus, STATUS_DRAFT)
                .set(StudentGrowthReport::getStatsJson, statsJson)
                .set(StudentGrowthReport::getStatus, STATUS_DRAFT)
                .set(StudentGrowthReport::getPublishedAt, null)
                .setSql("version = version + 1");
        if (periodEnd != null) {
            update.set(StudentGrowthReport::getPeriodEnd, periodEnd);
        }
        return reportMapper.update(null, update) > 0;
    }

    // ==================== 总评 / 发布 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentGrowthReport saveComment(Long id, String comment, Long teacherId) {
        StudentGrowthReport report = requireReport(id);
        boolean published = Integer.valueOf(STATUS_PUBLISHED).equals(report.getStatus());
        String trimmed = comment == null || comment.isBlank() ? null : comment.trim();
        boolean changed = !java.util.Objects.equals(trimmed, report.getTeacherComment());
        LambdaUpdateWrapper<StudentGrowthReport> wrapper = new LambdaUpdateWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getId, id)
                .set(StudentGrowthReport::getTeacherComment, trimmed);
        if (report.getTeacherId() == null && teacherId != null) {
            wrapper.set(StudentGrowthReport::getTeacherId, teacherId);
        }
        // INC-136：已发布报告的总评此前是「原地覆盖、不留版本、不留痕迹」——
        // 家长看到的内容可能已被改写，而 version 与发布时间不变，事后无法证明家长当时看到哪一版。
        // 修订时 version+1 并写严格审计日志，同时推送「内容已更新」通知（保持已发布，不打断家长查看）。
        if (published && changed) {
            wrapper.setSql("version = version + 1");
        }
        reportMapper.update(null, wrapper);
        StudentGrowthReport saved = reportMapper.selectById(id);
        fillDisplayNames(List.of(saved));
        if (published && changed) {
            try {
                operationLogService.logStrict("成长报告", "修订已发布报告的教师总评（报告id=" + id
                        + "，学员=" + (saved != null ? saved.getStudentName() : "")
                        + "，新version=" + (saved != null ? saved.getVersion() : "") + "）",
                        "GROWTH_REPORT", id);
            } catch (Exception e) {
                log.warn("成长报告总评修订日志写入失败: {}", e.getMessage());
            }
            if (parentNotifyService != null && saved != null) {
                com.pzhu.eduadmin.common.AfterCommitNotifier.run(() -> {
                    try {
                        parentNotifyService.notifyGrowthReportUpdated(saved);
                    } catch (Exception e) {
                        log.warn("成长报告更新通知失败: id={}", id, e);
                    }
                });
            }
        }
        return saved;
    }

    @Override
    public GrowthReportCommentDraftVO generateCommentDraft(Long id) {
        StudentGrowthReport report = requireReport(id);
        return GrowthCommentDraftBuilder.build(parseStats(report.getStatsJson()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudentGrowthReport publish(Long id) {        StudentGrowthReport report = requireReport(id);
        if (Integer.valueOf(STATUS_PUBLISHED).equals(report.getStatus())) {
            fillDisplayNames(List.of(report));
            return report;
        }
        int updated = reportMapper.update(null, new LambdaUpdateWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getId, id)
                .eq(StudentGrowthReport::getStatus, STATUS_DRAFT)
                .set(StudentGrowthReport::getStatus, STATUS_PUBLISHED)
                .set(StudentGrowthReport::getPublishedAt, LocalDateTime.now()));
        if (updated == 0) {
            StudentGrowthReport current = reportMapper.selectById(id);
            if (current != null && Integer.valueOf(STATUS_PUBLISHED).equals(current.getStatus())) {
                fillDisplayNames(List.of(current));
                return current;
            }
            throw new BusinessException(409, "报告状态已变更，请刷新后重试");
        }
        StudentGrowthReport saved = reportMapper.selectById(id);
        fillDisplayNames(List.of(saved));
        try {
            operationLogService.log("成长报告", "发布成长报告（学员=" + (saved != null ? saved.getStudentName() : "")
                    + "，报告id=" + id + "）", "GROWTH_REPORT", id);
        } catch (Exception e) {
            log.warn("成长报告发布操作日志写入失败: {}", e.getMessage());
        }
        return saved;
    }

    // ==================== 查询 ====================

    @Override
    public StudentGrowthReport findReport(Long studentId, Integer periodType, LocalDate periodStart) {
        if (studentId == null || periodStart == null) {
            return null;
        }
        return reportMapper.selectByPeriodIncludeDeleted(studentId, periodType, periodStart);
    }

    @Override
    public StudentGrowthReport getById(Long id) {
        StudentGrowthReport report = reportMapper.selectById(id);
        if (report == null) {
            throw new BusinessException(404, "成长报告不存在");
        }
        fillDisplayNames(List.of(report));
        return report;
    }

    @Override
    public List<StudentGrowthReport> listByStudent(Long studentId, boolean publishedOnly) {
        LambdaQueryWrapper<StudentGrowthReport> wrapper = new LambdaQueryWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getStudentId, studentId);
        if (publishedOnly) {
            wrapper.eq(StudentGrowthReport::getStatus, STATUS_PUBLISHED);
        }
        wrapper.orderByDesc(StudentGrowthReport::getPeriodStart).orderByDesc(StudentGrowthReport::getId);
        List<StudentGrowthReport> reports = reportMapper.selectList(wrapper);
        fillDisplayNames(reports);
        return reports;
    }

    @Override
    public com.baomidou.mybatisplus.extension.plugins.pagination.Page<StudentGrowthReport>
            pageByStudent(Long studentId, boolean publishedOnly, int pageNum, int pageSize) {
        LambdaQueryWrapper<StudentGrowthReport> wrapper = new LambdaQueryWrapper<StudentGrowthReport>()
                .eq(StudentGrowthReport::getStudentId, studentId);
        if (publishedOnly) {
            wrapper.eq(StudentGrowthReport::getStatus, STATUS_PUBLISHED);
        }
        // 明确按报告周期倒序（最新在前），同一周期按 id 倒序保证分页稳定
        wrapper.orderByDesc(StudentGrowthReport::getPeriodStart)
                .orderByDesc(StudentGrowthReport::getId);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<StudentGrowthReport> page =
                reportMapper.selectPage(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize), wrapper);
        fillDisplayNames(page.getRecords());
        return page;
    }

    @Override
    public List<StudentGrowthReport> listByTeacher(Long teacherId) {
        LambdaQueryWrapper<StudentGrowthReport> wrapper = new LambdaQueryWrapper<>();
        if (teacherId != null) {
            Set<Long> studentIds = teacherStudentIds(teacherId);
            if (studentIds.isEmpty()) {
                return List.of();
            }
            wrapper.in(StudentGrowthReport::getStudentId, studentIds);
        }
        wrapper.orderByDesc(StudentGrowthReport::getPeriodStart).orderByDesc(StudentGrowthReport::getId)
                .last("LIMIT 200");
        List<StudentGrowthReport> reports = reportMapper.selectList(wrapper);
        fillDisplayNames(reports);
        return reports;
    }

    @Override
    public List<Map<String, Object>> listForPortrait(Long studentId) {
        List<StudentGrowthReport> reports = listByStudent(studentId, false);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StudentGrowthReport report : reports) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", report.getId());
            row.put("studentId", report.getStudentId());
            row.put("studentName", report.getStudentName());
            row.put("periodType", report.getPeriodType());
            row.put("periodStart", report.getPeriodStart());
            row.put("periodEnd", report.getPeriodEnd());
            row.put("status", report.getStatus());
            row.put("version", report.getVersion());
            row.put("publishedAt", report.getPublishedAt());
            row.put("teacherComment", report.getTeacherComment());
            row.put("teacherId", report.getTeacherId());
            row.put("statsJson", report.getStatsJson());
            row.put("stats", parseStats(report.getStatsJson()));
            rows.add(row);
        }
        return rows;
    }

    @Override
    public List<Map<String, Object>> listTeacherStudents(Long teacherId) {
        Set<Long> classIds = teacherClassIds(teacherId);
        if (classIds.isEmpty()) {
            return List.of();
        }
        List<ClassStudent> memberships = classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                .in(ClassStudent::getClassId, classIds)
                .eq(ClassStudent::getStatus, 1));
        Set<Long> studentIds = memberships.stream().map(ClassStudent::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (studentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, Student> students = studentMapper.selectBatchIds(studentIds).stream()
                .collect(Collectors.toMap(Student::getId, s -> s, (a, b) -> a));
        Map<Long, ClassGroup> groups = classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, g -> g, (a, b) -> a));
        Map<Long, LinkedHashSet<String>> classNames = new LinkedHashMap<>();
        for (ClassStudent membership : memberships) {
            ClassGroup group = groups.get(membership.getClassId());
            if (group != null) {
                classNames.computeIfAbsent(membership.getStudentId(), k -> new LinkedHashSet<>())
                        .add(group.getClassName());
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Long studentId : studentIds) {
            Student student = students.get(studentId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("studentId", studentId);
            row.put("studentName", student != null ? student.getName() : "");
            row.put("className", String.join("、", classNames.getOrDefault(studentId, new LinkedHashSet<>())));
            rows.add(row);
            if (rows.size() >= 500) {
                break;
            }
        }
        return rows;
    }

    // ==================== 统计快照 ====================

    private Map<String, Object> computeStats(Long studentId, LocalDate start, LocalDate end) {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("period", Map.of("start", start.toString(), "end", end.toString()));
        stats.put("attendance", computeAttendance(studentId, start, end));
        stats.put("lessonConsumed", computeConsumedLessons(studentId, start, end));
        stats.put("certificateCount", countCertificates(studentId, start, end));
        stats.put("growthTags", collectGrowthTags(studentId, start, end));
        stats.put("homework", computeHomeworkStats(studentId, start, end));
        return stats;
    }

    private Map<String, Object> computeAttendance(Long studentId, LocalDate start, LocalDate end) {
        List<Attendance> attendances = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                .eq(Attendance::getStudentId, studentId));
        Map<Long, ScheduleLesson> lessons = loadLessons(attendances.stream()
                .map(Attendance::getLessonId).filter(Objects::nonNull).collect(Collectors.toSet()));
        long present = 0;
        long total = 0;
        for (Attendance attendance : attendances) {
            ScheduleLesson lesson = lessons.get(attendance.getLessonId());
            if (lesson == null || lesson.getLessonDate() == null
                    || lesson.getLessonDate().isBefore(start) || lesson.getLessonDate().isAfter(end)) {
                continue;
            }
            Integer status = attendance.getStatus();
            if (status == null) {
                continue;
            }
            if (status == 1 || status == 2) {
                present++;
            }
            if (status >= 1 && status <= 4) {
                total++;
            }
        }
        double rate = total == 0 ? 0.0 : Math.round((double) present / total * 100.0) / 100.0;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("total", total);
        row.put("present", present);
        row.put("rate", rate);
        return row;
    }

    private double computeConsumedLessons(Long studentId, LocalDate start, LocalDate end) {
        // V43：同时纳入 source_type=3 回冲流水，按 -change_amount 求净消耗（扣减为负、回冲为正）。
        List<LessonFlow> flows = lessonFlowMapper.selectList(new LambdaQueryWrapper<LessonFlow>()
                .eq(LessonFlow::getStudentId, studentId)
                .in(LessonFlow::getSourceType, List.of(2, 3))
                .ge(LessonFlow::getCreateTime, start.atStartOfDay())
                .le(LessonFlow::getCreateTime, end.atTime(23, 59, 59)));
        BigDecimal consumed = flows.stream()
                .map(LessonFlow::getChangeAmount)
                .filter(Objects::nonNull)
                .map(BigDecimal::negate)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .max(BigDecimal.ZERO);
        return consumed.doubleValue();
    }

    private long countCertificates(Long studentId, LocalDate start, LocalDate end) {
        // INC-139：获证数必须只算「真正有效的证书」。
        // 原条件只有 status=3 + 发证时间区间：撤销发证后（certificate_status=2、编号仍保留）
        // 报告里依旧计为已获证；无编号但状态被误置为 3 的行同样被计入。
        // certificate_status 为 NULL 表示历史有效数据，不能因 `<> 2` 被 SQL 三值逻辑排除。
        return examSignupMapper.selectCount(new LambdaQueryWrapper<ExamSignup>()
                .eq(ExamSignup::getStudentId, studentId)
                .eq(ExamSignup::getStatus, 3)
                .isNotNull(ExamSignup::getCertificateNo)
                .ne(ExamSignup::getCertificateNo, "")
                .and(w -> w.isNull(ExamSignup::getCertificateStatus)
                        .or().ne(ExamSignup::getCertificateStatus, 2))
                .ge(ExamSignup::getCertificateIssuedAt, start.atStartOfDay())
                .le(ExamSignup::getCertificateIssuedAt, end.atTime(23, 59, 59)));
    }

    private List<String> collectGrowthTags(Long studentId, LocalDate start, LocalDate end) {
        List<LearningRecord> records = learningRecordMapper.selectList(new LambdaQueryWrapper<LearningRecord>()
                .eq(LearningRecord::getStudentId, studentId)
                .ge(LearningRecord::getCreateTime, start.atStartOfDay())
                .le(LearningRecord::getCreateTime, end.atTime(23, 59, 59))
                .orderByDesc(LearningRecord::getCreateTime));
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (LearningRecord record : records) {
            if (record.getGrowthTag() != null && !record.getGrowthTag().isBlank()) {
                tags.add(record.getGrowthTag().trim());
            }
            if (tags.size() >= 20) {
                break;
            }
        }
        return new ArrayList<>(tags);
    }

    private Map<String, Object> computeHomeworkStats(Long studentId, LocalDate start, LocalDate end) {
        long totalHomeworks = countHomeworksInPeriod(studentId, start, end);
        List<HomeworkSubmission> submissions = homeworkSubmissionMapper.selectList(
                new LambdaQueryWrapper<HomeworkSubmission>()
                        .eq(HomeworkSubmission::getStudentId, studentId));
        List<HomeworkSubmission> inPeriod = submissions.stream()
                .filter(s -> inPeriod(submissionTime(s), start, end))
                .toList();

        int numericCount = 0;
        int gradeCount = 0;
        int otherCount = 0;
        int ungradedCount = 0;
        double numericSum = 0.0;
        double gradeSum = 0.0;
        Map<String, Integer> distribution = new LinkedHashMap<>();
        List<Map<String, Object>> trend = new ArrayList<>();
        for (HomeworkSubmission submission : inPeriod) {
            String raw = submission.getScore();
            if (raw == null || raw.isBlank()) {
                ungradedCount++;
                continue;
            }
            String score = raw.trim();
            if (NUMERIC_SCORE.matcher(score).matches()) {
                double value = Double.parseDouble(score);
                numericCount++;
                numericSum += value;
                LocalDateTime time = submissionTime(submission);
                Map<String, Object> point = new LinkedHashMap<>();
                point.put("date", time != null ? time.toLocalDate().toString() : "");
                point.put("score", value);
                trend.add(point);
            } else {
                String grade = score.toUpperCase(Locale.ROOT);
                Integer converted = GRADE_SCORES.get(grade);
                if (converted != null) {
                    gradeCount++;
                    gradeSum += converted;
                    distribution.merge(grade, 1, Integer::sum);
                } else {
                    otherCount++;
                    distribution.merge(score, 1, Integer::sum);
                }
            }
        }
        trend.sort(Comparator.comparing(p -> String.valueOf(p.get("date"))));

        Map<String, Object> homework = new LinkedHashMap<>();
        homework.put("total", totalHomeworks);
        homework.put("submitted", inPeriod.size());
        homework.put("reviewed", inPeriod.stream()
                .filter(s -> Integer.valueOf(2).equals(s.getStatus())).count());
        homework.put("numericCount", numericCount);
        homework.put("gradeCount", gradeCount);
        homework.put("otherCount", otherCount);
        homework.put("ungradedCount", ungradedCount);
        homework.put("numericAvg", numericCount == 0 ? 0.0 : round1(numericSum / numericCount));
        homework.put("gradeAvg", gradeCount == 0 ? 0.0 : round1(gradeSum / gradeCount));
        homework.put("gradeNote", "等级折算，仅供参考");
        // 样本 >= 3 才输出趋势序列，避免 1~2 个点造成过度解读
        homework.put("trend", numericCount >= 3
                ? trend.subList(0, Math.min(trend.size(), MAX_TREND_SAMPLES)) : List.of());
        homework.put("gradeDistribution", distribution);
        return homework;
    }

    private long countHomeworksInPeriod(Long studentId, LocalDate start, LocalDate end) {
        Set<Long> classIds = activeClassIds(studentId);
        if (classIds.isEmpty()) {
            return 0L;
        }
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(new LambdaQueryWrapper<ScheduleLesson>()
                .in(ScheduleLesson::getClassId, classIds)
                .ge(ScheduleLesson::getLessonDate, start)
                .le(ScheduleLesson::getLessonDate, end));
        Set<Long> lessonIds = lessons.stream().map(ScheduleLesson::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (lessonIds.isEmpty()) {
            return 0L;
        }
        Long count = homeworkMapper.selectCount(new LambdaQueryWrapper<Homework>()
                .in(Homework::getLessonId, lessonIds));
        return count != null ? count : 0L;
    }

    private Set<Long> activeClassIds(Long studentId) {
        return classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getClassId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<Long, ScheduleLesson> loadLessons(Set<Long> lessonIds) {
        if (lessonIds == null || lessonIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return scheduleLessonMapper.selectBatchIds(lessonIds).stream()
                .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
    }

    private LocalDateTime submissionTime(HomeworkSubmission submission) {
        if (submission.getSubmittedAt() != null) {
            return submission.getSubmittedAt();
        }
        return submission.getCreateTime();
    }

    private boolean inPeriod(LocalDateTime time, LocalDate start, LocalDate end) {
        return time != null
                && !time.isBefore(start.atStartOfDay())
                && !time.isAfter(end.atTime(23, 59, 59));
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private String serializeStats(Map<String, Object> stats) {
        try {
            return objectMapper.writeValueAsString(stats);
        } catch (Exception e) {
            throw new BusinessException(500, "统计快照序列化失败");
        }
    }

    private Map<String, Object> parseStats(String statsJson) {
        if (statsJson == null || statsJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(statsJson, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    // ==================== 内部工具 ====================

    private StudentGrowthReport requireReport(Long id) {
        StudentGrowthReport report = reportMapper.selectById(id);
        if (report == null) {
            throw new BusinessException(404, "成长报告不存在");
        }
        return report;
    }

    private void validatePeriod(GrowthReportGenerateRequest request) {
        if (request.getPeriodType() == null
                || (request.getPeriodType() != 1 && request.getPeriodType() != 2)) {
            throw new BusinessException(400, "周期类型只能为 1(月度) 或 2(学期)");
        }
        if (request.getPeriodStart() == null || request.getPeriodEnd() == null) {
            throw new BusinessException(400, "统计周期不能为空");
        }
        if (request.getPeriodStart().isAfter(request.getPeriodEnd())) {
            throw new BusinessException(400, "周期开始日不能晚于结束日");
        }
    }

    private Set<Long> teacherClassIds(Long teacherId) {
        if (teacherId == null) {
            return Set.of();
        }
        // 当前任课关系：只看班级当前 teacher_id，不把历史代课/前任教师的班带进来
        return classGroupMapper.selectList(new LambdaQueryWrapper<com.pzhu.eduadmin.modules.course.entity.ClassGroup>()
                        .eq(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getTeacherId, teacherId)
                        .eq(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getStatus, 1))
                .stream().map(com.pzhu.eduadmin.modules.course.entity.ClassGroup::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<Long> teacherStudentIds(Long teacherId) {
        Set<Long> classIds = teacherClassIds(teacherId);
        if (classIds.isEmpty()) {
            return Set.of();
        }
        return classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .in(ClassStudent::getClassId, classIds)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getStudentId).filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** 批量回填学员姓名与在读班级名（展示用，不落库） */
    private void fillDisplayNames(List<StudentGrowthReport> reports) {
        if (reports == null || reports.isEmpty()) {
            return;
        }
        Set<Long> studentIds = reports.stream().map(StudentGrowthReport::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Student> students = studentIds.isEmpty() ? Collections.emptyMap()
                : studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(Student::getId, s -> s, (a, b) -> a));
        List<ClassStudent> memberships = studentIds.isEmpty() ? List.of()
                : classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .in(ClassStudent::getStudentId, studentIds)
                        .eq(ClassStudent::getStatus, 1));
        Set<Long> classIds = memberships.stream().map(ClassStudent::getClassId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ClassGroup> groups = classIds.isEmpty() ? Collections.emptyMap()
                : classGroupMapper.selectBatchIds(classIds).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, g -> g, (a, b) -> a));
        Map<Long, LinkedHashSet<String>> classNames = new LinkedHashMap<>();
        for (ClassStudent membership : memberships) {
            ClassGroup group = groups.get(membership.getClassId());
            if (group != null) {
                classNames.computeIfAbsent(membership.getStudentId(), k -> new LinkedHashSet<>())
                        .add(group.getClassName());
            }
        }
        for (StudentGrowthReport report : reports) {
            Student student = students.get(report.getStudentId());
            report.setStudentName(student != null ? student.getName() : "");
            report.setClassName(String.join("、",
                    classNames.getOrDefault(report.getStudentId(), new LinkedHashSet<>())));
        }
    }
}
