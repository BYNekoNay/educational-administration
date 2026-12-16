package com.pzhu.eduadmin.modules.learning.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkReviewRequest;
import com.pzhu.eduadmin.modules.learning.dto.HomeworkSubmitRequest;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkSubmissionMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 作业提交与批改服务实现（作业双向闭环）。
 *
 * <p>行级隔离口径：</p>
 * <ul>
 *   <li>家长提交：必须与学员存在绑定，且学员在作业对应班级在册（class_student status=1）；</li>
 *   <li>教师批改/查看名册：TEACHER 角色必须是作业布置教师（homework.teacher_id），
 *       SUPER_ADMIN/EDU_ADMIN 放行（与现有 checkTeacherLessonAccess 口径一致）；</li>
 *   <li>已批改（status=2）的提交，家长不可再改、教师不可重复批改。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HomeworkSubmissionServiceImpl implements HomeworkSubmissionService {

    private final HomeworkSubmissionMapper submissionMapper;
    private final HomeworkMapper homeworkMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final StudentMapper studentMapper;
    private final ObjectMapper objectMapper;
    private final com.pzhu.eduadmin.modules.file.service.FileAssetService fileAssetService;

    private static final int STATUS_SUBMITTED = 1;
    private static final int STATUS_REVIEWED = 2;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public HomeworkSubmission submit(Long homeworkId, Long parentUserId, HomeworkSubmitRequest request) {
        if (request == null || request.getStudentId() == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        Homework homework = homeworkMapper.selectById(homeworkId);
        if (homework == null) {
            throw new BusinessException(404, "作业不存在");
        }
        ScheduleLesson lesson = scheduleLessonMapper.selectById(homework.getLessonId());
        if (lesson == null || lesson.getClassId() == null) {
            throw new BusinessException(404, "作业对应的课次不存在或未关联班级");
        }
        // 1. 家长-学员绑定归属校验
        Long binding = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, request.getStudentId()));
        if (binding == null || binding == 0) {
            throw new BusinessException(403, "您与该学员没有绑定关系，无法提交作业");
        }
        // 2. 学员必须在该作业对应班级在册
        checkStudentInClass(request.getStudentId(), lesson.getClassId());
        // 2.5 截止时间硬拦截（INC-64）：教师端设置了 deadline 就以此为准，
        // 逾期一律 409，教师可通过修改截止时间放行。原实现只在布置作业时校验，
        // 家长端可以无限期补交，deadline 形同虚设。
        if (homework.getDeadline() != null && LocalDateTime.now().isAfter(homework.getDeadline())) {
            throw new BusinessException(409, "作业已过截止时间（"
                    + homework.getDeadline().toLocalDate() + " "
                    + homework.getDeadline().toLocalTime().withNano(0)
                    + "），无法提交，请联系教师延期");
        }
        // 3. 内容与附件至少一项
        boolean hasContent = StringUtils.hasText(request.getContent());
        boolean hasAttachments = request.getAttachmentUrls() != null
                && request.getAttachmentUrls().stream().anyMatch(StringUtils::hasText);
        if (!hasContent && !hasAttachments) {
            throw new BusinessException(400, "提交内容与附件至少填写一项");
        }

        HomeworkSubmission existing = submissionMapper.selectOne(
                new LambdaQueryWrapper<HomeworkSubmission>()
                        .eq(HomeworkSubmission::getHomeworkId, homeworkId)
                        .eq(HomeworkSubmission::getStudentId, request.getStudentId()));
        if (existing != null && existing.getStatus() != null && existing.getStatus() == STATUS_REVIEWED) {
            throw new BusinessException(409, "该作业已批改，不允许再次修改");
        }

        // 落库前校验附件归属：必须是当前操作人可读、且未被其他业务占用的文件
        List<String> attachmentUrls = sanitizeAttachmentUrls(request.getAttachmentUrls());
        validateAttachmentOwnership(attachmentUrls, existing == null ? null : existing.getId());
        String attachmentJson = serializeAttachments(attachmentUrls);
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            HomeworkSubmission submission = new HomeworkSubmission();
            submission.setHomeworkId(homeworkId);
            submission.setStudentId(request.getStudentId());
            submission.setParentUserId(parentUserId);
            submission.setContent(hasContent ? request.getContent().trim() : null);
            submission.setAttachmentUrls(attachmentJson);
            submission.setStatus(STATUS_SUBMITTED);
            submission.setSubmittedAt(now);
            try {
                submissionMapper.insert(submission);
            } catch (org.springframework.dao.DuplicateKeyException e) {
                // 并发重复提交竞态：按覆盖更新处理（与二次提交语义一致）
                HomeworkSubmission overwritten = overwritePending(homeworkId, request.getStudentId(), parentUserId,
                        hasContent ? request.getContent().trim() : null, attachmentJson, now);
                bindAttachments(overwritten.getId(), attachmentUrls);
                return overwritten;
            }
            bindAttachments(submission.getId(), attachmentUrls);
            return submission;
        }
        HomeworkSubmission overwritten = overwritePending(homeworkId, request.getStudentId(), parentUserId,
                hasContent ? request.getContent().trim() : null, attachmentJson, now);
        bindAttachments(overwritten.getId(), attachmentUrls);
        return overwritten;
    }

    /**
     * 清洗附件列表：去空白、trim、仅保留 /api/files/ 前缀、最多 9 个。
     */
    private List<String> sanitizeAttachmentUrls(List<String> attachmentUrls) {
        if (attachmentUrls == null) {
            return List.of();
        }
        return attachmentUrls.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .filter(url -> url.startsWith("/api/files/"))
                .limit(9)
                .toList();
    }

    /**
     * 作业附件归属校验（IDOR 修复）：
     * <ol>
     *   <li>当前操作人必须对文件有读权限（{@link FileAssetService#canRead}），否则 403；</li>
     *   <li>文件不得已归属其他业务（其他提交/证书/课堂瞬间/合同等），否则 403；
     *       仅允许引用本次提交自己已绑定的历史附件（待批改状态下重复提交）。</li>
     * </ol>
     */
    private void validateAttachmentOwnership(List<String> urls, Long currentSubmissionId) {
        if (urls == null || urls.isEmpty()) {
            return;
        }
        com.pzhu.eduadmin.security.LoginUser currentUser =
                com.pzhu.eduadmin.security.CurrentUserHolder.get();
        for (String url : urls) {
            String storedName = com.pzhu.eduadmin.modules.file.service.FileAssetService.storedNameOf(url);
            if (storedName == null) {
                throw new BusinessException(403, "附件路径非法");
            }
            if (!fileAssetService.canRead(storedName, currentUser)) {
                throw new BusinessException(403, "无权使用该附件，请重新上传");
            }
            com.pzhu.eduadmin.modules.file.entity.FileAsset asset = fileAssetService.findByStoredName(storedName);
            if (asset != null && asset.getBizType() != null) {
                boolean sameSubmission = com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK
                        .equals(asset.getBizType())
                        && currentSubmissionId != null && currentSubmissionId.equals(asset.getBizId());
                if (!sameSubmission) {
                    throw new BusinessException(403, "该附件已归属其他业务，不能重复使用");
                }
            }
        }
    }

    /** E2：把提交附件回填绑定到本次提交，供文件下载时做归属鉴权 */
    private void bindAttachments(Long submissionId, java.util.List<String> urls) {
        if (submissionId == null || urls == null || urls.isEmpty()) {
            return;
        }
        for (String url : urls) {
            try {
                fileAssetService.bind(url,
                        com.pzhu.eduadmin.modules.file.service.FileAssetService.BIZ_HOMEWORK, submissionId);
            } catch (Exception ignored) {
                // 归属回填失败不影响提交本身；历史文件仍可按无归属规则处理
            }
        }
    }

    /** 覆盖待批改记录：更新内容/附件/提交时间（CAS 锁定 status=1 防与批改并发竞争）。 */
    private HomeworkSubmission overwritePending(Long homeworkId, Long studentId, Long parentUserId,
                                                String content, String attachmentJson, LocalDateTime now) {
        int updated = submissionMapper.update(null,
                new LambdaUpdateWrapper<HomeworkSubmission>()
                        .eq(HomeworkSubmission::getHomeworkId, homeworkId)
                        .eq(HomeworkSubmission::getStudentId, studentId)
                        .eq(HomeworkSubmission::getStatus, STATUS_SUBMITTED)
                        .set(HomeworkSubmission::getParentUserId, parentUserId)
                        .set(HomeworkSubmission::getContent, content)
                        .set(HomeworkSubmission::getAttachmentUrls, attachmentJson)
                        .set(HomeworkSubmission::getSubmittedAt, now));
        if (updated == 0) {
            throw new BusinessException(409, "该作业已批改，不允许再次修改");
        }
        return submissionMapper.selectOne(new LambdaQueryWrapper<HomeworkSubmission>()
                .eq(HomeworkSubmission::getHomeworkId, homeworkId)
                .eq(HomeworkSubmission::getStudentId, studentId));
    }

    @Override
    public List<Map<String, Object>> listSubmissionsForTeacher(Long homeworkId) {
        Homework homework = homeworkMapper.selectById(homeworkId);
        if (homework == null) {
            throw new BusinessException(404, "作业不存在");
        }
        ScheduleLesson lesson = scheduleLessonMapper.selectById(homework.getLessonId());
        if (lesson == null || lesson.getClassId() == null) {
            throw new BusinessException(404, "作业对应的课次不存在或未关联班级");
        }
        // 班级全部在班学员（含软删学员取名兜底）
        List<ClassStudent> roster = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, lesson.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        if (roster.isEmpty()) {
            return List.of();
        }
        Set<Long> studentIds = roster.stream().map(ClassStudent::getStudentId).collect(Collectors.toSet());
        Map<Long, String> studentNames = studentMapper.selectNamesByIdsIncludeDeleted(studentIds).stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> m.get("name") != null ? (String) m.get("name") : "",
                        (a, b) -> a));
        Map<Long, HomeworkSubmission> byStudent = submissionMapper.selectList(
                        new LambdaQueryWrapper<HomeworkSubmission>()
                                .eq(HomeworkSubmission::getHomeworkId, homeworkId))
                .stream()
                .collect(Collectors.toMap(HomeworkSubmission::getStudentId, s -> s, (a, b) -> a));

        List<Map<String, Object>> rows = new ArrayList<>(roster.size());
        for (ClassStudent cs : roster) {
            HomeworkSubmission s = byStudent.get(cs.getStudentId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("studentId", cs.getStudentId());
            row.put("studentName", studentNames.getOrDefault(cs.getStudentId(), ""));
            row.put("status", s == null ? 0 : s.getStatus());
            row.put("submissionId", s == null ? null : s.getId());
            row.put("content", s == null ? null : s.getContent());
            row.put("attachmentUrls", s == null ? null : deserializeAttachments(s.getAttachmentUrls()));
            row.put("score", s == null ? null : s.getScore());
            row.put("teacherComment", s == null ? null : s.getTeacherComment());
            row.put("submittedAt", s == null ? null : s.getSubmittedAt());
            row.put("late", s != null && s.getSubmittedAt() != null && homework.getDeadline() != null
                    && s.getSubmittedAt().isAfter(homework.getDeadline()));
            row.put("reviewedAt", s == null ? null : s.getReviewedAt());
            rows.add(row);
        }
        return rows;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public HomeworkSubmission review(Long homeworkId, Long studentId, Long reviewerId, boolean teacherRole,
                                     HomeworkReviewRequest request) {
        Homework homework = homeworkMapper.selectById(homeworkId);
        if (homework == null) {
            throw new BusinessException(404, "作业不存在");
        }
        // 教师只能批改自己布置的作业（SUPER_ADMIN/EDU_ADMIN 放行，与现有行级隔离口径一致）
        if (teacherRole && homework.getTeacherId() != null
                && !homework.getTeacherId().equals(reviewerId)) {
            throw new BusinessException(403, "只能批改自己布置的作业");
        }
        ScheduleLesson lesson = scheduleLessonMapper.selectById(homework.getLessonId());
        if (lesson == null || lesson.getClassId() == null) {
            throw new BusinessException(404, "作业对应的课次不存在或未关联班级");
        }
        checkStudentInClass(studentId, lesson.getClassId());
        if (request == null || (!StringUtils.hasText(request.getScore())
                && !StringUtils.hasText(request.getTeacherComment()))) {
            throw new BusinessException(400, "评分与评语至少填写一项");
        }
        // INC-90：score 列是自由文本，前端既可能传分数也可能传「优秀/良好」等等级。
        // 之前完全不校验，`999`、`-5`、`101`、乱码都能入库，家长端「查看作业」原样显示，
        // 批量统计里还会把脏值当成有效评分混进均值。这里按「数字分数 或 白名单等级」二选一收紧。
        if (StringUtils.hasText(request.getScore())) {
            request.setScore(normalizeScore(request.getScore().trim()));
        }

        HomeworkSubmission submission = submissionMapper.selectOne(
                new LambdaQueryWrapper<HomeworkSubmission>()
                        .eq(HomeworkSubmission::getHomeworkId, homeworkId)
                        .eq(HomeworkSubmission::getStudentId, studentId));
        if (submission == null) {
            throw new BusinessException(409, "该学员尚未提交作业，无法批改");
        }
        if (submission.getStatus() != null && submission.getStatus() == STATUS_REVIEWED) {
            throw new BusinessException(409, "该作业已批改，不可重复批改");
        }
        // CAS：status 1→2，防并发重复批改
        int updated = submissionMapper.update(null,
                new LambdaUpdateWrapper<HomeworkSubmission>()
                        .eq(HomeworkSubmission::getId, submission.getId())
                        .eq(HomeworkSubmission::getStatus, STATUS_SUBMITTED)
                        .set(HomeworkSubmission::getStatus, STATUS_REVIEWED)
                        .set(HomeworkSubmission::getScore,
                                StringUtils.hasText(request.getScore()) ? request.getScore().trim() : null)
                        .set(HomeworkSubmission::getTeacherComment,
                                StringUtils.hasText(request.getTeacherComment()) ? request.getTeacherComment().trim() : null)
                        .set(HomeworkSubmission::getReviewerTeacherId, reviewerId)
                        .set(HomeworkSubmission::getReviewedAt, LocalDateTime.now()));
        if (updated == 0) {
            throw new BusinessException(409, "该作业已被批改，请刷新后重试");
        }
        submission.setStatus(STATUS_REVIEWED);
        submission.setScore(StringUtils.hasText(request.getScore()) ? request.getScore().trim() : null);
        submission.setTeacherComment(StringUtils.hasText(request.getTeacherComment())
                ? request.getTeacherComment().trim() : null);
        submission.setReviewerTeacherId(reviewerId);
        submission.setReviewedAt(LocalDateTime.now());
        return submission;
    }

    @Override
    public void fillSubmissionInfo(List<Homework> homeworks, Long studentId) {
        if (homeworks == null || homeworks.isEmpty() || studentId == null) {
            return;
        }
        Set<Long> homeworkIds = homeworks.stream().map(Homework::getId).collect(Collectors.toSet());
        Map<Long, HomeworkSubmission> byHomework = submissionMapper.selectList(
                        new LambdaQueryWrapper<HomeworkSubmission>()
                                .eq(HomeworkSubmission::getStudentId, studentId)
                                .in(HomeworkSubmission::getHomeworkId, homeworkIds))
                .stream()
                .collect(Collectors.toMap(HomeworkSubmission::getHomeworkId, s -> s, (a, b) -> a));
        for (Homework h : homeworks) {
            HomeworkSubmission s = byHomework.get(h.getId());
            h.setSubmissionId(s == null ? null : s.getId());
            h.setSubmissionStatus(s == null ? 0 : s.getStatus());
            h.setSubmissionContent(s == null ? null : s.getContent());
            h.setSubmissionAttachmentUrls(s == null ? null : s.getAttachmentUrls());
            h.setSubmissionScore(s == null ? null : s.getScore());
            h.setSubmissionComment(s == null ? null : s.getTeacherComment());
            h.setSubmittedAt(s == null ? null : s.getSubmittedAt());
            h.setReviewedAt(s == null ? null : s.getReviewedAt());
        }
    }

    // ==================== 内部工具 ====================

    /** INC-90：允许的等级型评分白名单（数字分数之外的另一类合法值）。 */
    private static final java.util.Set<String> SCORE_GRADES = java.util.Set.of(
            "优秀", "良好", "合格", "待改进", "不合格", "A", "B", "C", "D");

    /**
     * INC-90：作业评分入参归一化。
     *
     * <p>{@code homework_submission.score} 是自由文本列，前端既可能传分数也可能传等级文案，
     * 此前完全不校验：{@code 999}、{@code -5}、{@code 101}、任意乱码都能入库，
     * 家长端「查看作业」原样显示，批量统计还会把脏值当作有效评分混入均值。
     * 这里收紧为「0-100 数字 或 等级白名单」二选一。</p>
     */
    private String normalizeScore(String raw) {
        if (SCORE_GRADES.contains(raw)) {
            return raw;
        }
        try {
            java.math.BigDecimal v = new java.math.BigDecimal(raw);
            if (v.compareTo(java.math.BigDecimal.ZERO) < 0
                    || v.compareTo(new java.math.BigDecimal("100")) > 0) {
                throw new BusinessException(400, "评分需在 0-100 之间，当前为 " + raw);
            }
            return v.stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "评分只能是 0-100 的数字，或 "
                    + String.join("/", SCORE_GRADES) + "；当前为「" + raw + "」");
        }
    }

    private void checkStudentInClass(Long studentId, Long classId) {
        // A5：统一走「学员是否在班」公共件（class_student.status=1），与考勤/补课同口径
        com.pzhu.eduadmin.common.ClassMembership.assertInClass(classStudentMapper,
                studentId, classId, "该学员不在该作业对应的班级中");
    }

    /** 附件列表 → JSON 数组字符串；过滤非法前缀与空白项，最多 9 个。 */
    private String serializeAttachments(List<String> attachmentUrls) {
        if (attachmentUrls == null) {
            return null;
        }
        List<String> valid = attachmentUrls.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .filter(url -> url.startsWith("/api/files/"))
                .limit(9)
                .toList();
        if (valid.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(valid);
        } catch (Exception e) {
            log.warn("作业附件序列化失败，按无附件处理", e);
            return null;
        }
    }

    /** JSON 数组字符串 → 列表（解析失败降级为空列表，不阻塞展示）。 */
    private List<String> deserializeAttachments(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            log.warn("作业附件反序列化失败: {}", json, e);
            return List.of();
        }
    }
}
