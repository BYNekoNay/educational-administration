package com.pzhu.eduadmin.modules.enrollment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.dto.ClassConflictVO;
import com.pzhu.eduadmin.modules.enrollment.dto.ParentClassVO;
import com.pzhu.eduadmin.modules.enrollment.dto.ParentEnrollmentSnapshotVO;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.TeacherPublicProfileService;
import com.pzhu.eduadmin.modules.user.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EnrollmentServiceImpl implements EnrollmentService {

    private final EnrollmentMapper enrollmentMapper;
    private final EnrollmentContractMapper contractMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final StudentMapper studentMapper;
    private final UserMapper userMapper;
    private final CourseMapper courseMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final PaymentRecordMapper paymentRecordMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final SysConfigService sysConfigService;
    private final UserService userService;
    private final TeacherPublicProfileService teacherPublicProfileService;
    private final com.pzhu.eduadmin.modules.notification.service.ParentNotifyService parentNotifyService;

    /** 可选缓存管理器：定时任务仅在确实更新了数据时清缓存，避免空跑每分钟击穿看板缓存。 */
    @Autowired(required = false)
    private CacheManager cacheManager;

    private void evictDashboardCachesIfNeeded(int updated) {
        if (updated <= 0 || cacheManager == null) {
            return;
        }
        for (String name : new String[]{CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }

    private static final Map<String, SFunction<Enrollment, ?>> ENROLLMENT_SORT_MAP = Map.of(
            "id", Enrollment::getId,
            "createTime", Enrollment::getCreateTime,
            "status", Enrollment::getStatus
    );
    private static final Duration PARENT_SNAPSHOT_TTL = Duration.ofMinutes(5);
    private final ConcurrentMap<String, ParentSnapshotRecord> parentSnapshotRecords = new ConcurrentHashMap<>();
    private Clock parentSnapshotClock = Clock.systemDefaultZone();

    @Override
    public Page<Enrollment> page(int pageNum, int pageSize, Integer status, String sortField, String sortOrder) {
        return page(pageNum, pageSize, status, sortField, sortOrder, null, null, null, null, null);
    }

    @Override
    public Page<Enrollment> page(int pageNum, int pageSize, Integer status, String sortField, String sortOrder,
                                 String keyword, Long courseId, Long classId, String dateFrom, String dateTo) {
        LocalDate from = parseDate(dateFrom, "dateFrom");
        LocalDate to = parseDate(dateTo, "dateTo");
        LambdaQueryWrapper<Enrollment> wrapper = new LambdaQueryWrapper<>();
        // 状态筛选：原实现完全忽略该参数，导致「待审核 / 待缴费」筛选无效
        if (status != null) {
            wrapper.eq(Enrollment::getStatus, status);
        }
        wrapper.eq(courseId != null, Enrollment::getCourseId, courseId);
        wrapper.eq(classId != null, Enrollment::getClassId, classId);
        if (from != null) {
            wrapper.ge(Enrollment::getCreateTime, from.atStartOfDay());
        }
        if (to != null) {
            wrapper.lt(Enrollment::getCreateTime, to.plusDays(1).atStartOfDay());
        }
        applyKeyword(wrapper, keyword);
        QueryHelper.applySort(wrapper, sortField, sortOrder, ENROLLMENT_SORT_MAP, () -> wrapper.orderByDesc(Enrollment::getCreateTime));
        Page<Enrollment> page = enrollmentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateNames(page.getRecords());
        populateContractStatus(page.getRecords());
        return page;
    }

    /**
     * 批量回填合同状态（避免 N+1）：
     * 优先按报名 id 关联，其次按「学员 + 课程」回退（兼容历史合同未写/写错 enrollment_id 的数据）。
     * 同一报名/学员课程取最新一条合同（id 最大）；无合同为 NONE。
     */
    private void populateContractStatus(List<Enrollment> list) {
        if (list == null || list.isEmpty()) return;
        for (Enrollment e : list) {
            e.setContractStatus("NONE");
        }
        Set<Long> enrollmentIds = list.stream().map(Enrollment::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (enrollmentIds.isEmpty()) return;

        Map<Long, EnrollmentContract> latestByEnrollment = new HashMap<>();
        List<EnrollmentContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<EnrollmentContract>()
                        .in(EnrollmentContract::getEnrollmentId, enrollmentIds)
                        .orderByDesc(EnrollmentContract::getId));
        for (EnrollmentContract contract : contracts) {
            // 已按 id 倒序，首条即最新合同
            latestByEnrollment.putIfAbsent(contract.getEnrollmentId(), contract);
        }

        List<Enrollment> missing = list.stream()
                .filter(e -> !latestByEnrollment.containsKey(e.getId()))
                .toList();
        if (!missing.isEmpty()) {
            latestByEnrollment.putAll(findLatestByStudentAndCourse(missing));
        }

        for (Enrollment e : list) {
            EnrollmentContract contract = latestByEnrollment.get(e.getId());
            if (contract != null) {
                e.setContractStatus(toContractStatus(contract.getStatus()));
            }
        }
    }

    /** 回退关联：按学员查合同，再用合同所属报名的课程与当前报名课程匹配，取各「学员+课程」最新合同 */
    private Map<Long, EnrollmentContract> findLatestByStudentAndCourse(List<Enrollment> missing) {
        Set<Long> studentIds = missing.stream().map(Enrollment::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (studentIds.isEmpty()) return Collections.emptyMap();

        List<EnrollmentContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<EnrollmentContract>()
                        .in(EnrollmentContract::getStudentId, studentIds)
                        .orderByDesc(EnrollmentContract::getId));
        if (contracts.isEmpty()) return Collections.emptyMap();

        Set<Long> contractEnrollmentIds = contracts.stream().map(EnrollmentContract::getEnrollmentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Long> courseIdByEnrollment = contractEnrollmentIds.isEmpty()
                ? Collections.emptyMap()
                : enrollmentMapper.selectBatchIds(contractEnrollmentIds).stream()
                        .filter(en -> en.getCourseId() != null)
                        .collect(Collectors.toMap(Enrollment::getId, Enrollment::getCourseId, (a, b) -> a));

        Map<String, EnrollmentContract> latestByStudentCourse = new HashMap<>();
        for (EnrollmentContract contract : contracts) {
            Long courseId = courseIdByEnrollment.get(contract.getEnrollmentId());
            if (courseId == null || contract.getStudentId() == null) continue;
            latestByStudentCourse.putIfAbsent(contract.getStudentId() + ":" + courseId, contract);
        }

        Map<Long, EnrollmentContract> result = new HashMap<>();
        for (Enrollment enrollment : missing) {
            EnrollmentContract contract = latestByStudentCourse.get(
                    enrollment.getStudentId() + ":" + enrollment.getCourseId());
            if (contract != null) {
                result.put(enrollment.getId(), contract);
            }
        }
        return result;
    }

    /** 合同状态映射：1-待签署 => PENDING；2-已签署/3-已归档 => SIGNED；4-已终止 => TERMINATED */
    private String toContractStatus(Integer status) {
        if (status == null) return "NONE";
        return switch (status) {
            case 1 -> "PENDING";
            case 2, 3 -> "SIGNED";
            case 4 -> "TERMINATED";
            default -> "NONE";
        };
    }

    /** 关键字：学员姓名或课程名模糊匹配；无命中时显式返回空集（避免退化为全量） */
    private void applyKeyword(LambdaQueryWrapper<Enrollment> wrapper, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return;
        }
        String kw = keyword.trim();
        List<Long> studentIds = studentMapper.selectIdsByNameLikeIncludeDeleted(kw).stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .collect(Collectors.toList());
        List<Long> courseIds = courseMapper.selectIdsByNameLikeIncludeDeleted(kw).stream()
                .map(row -> ((Number) row.get("id")).longValue())
                .collect(Collectors.toList());
        if (studentIds.isEmpty() && courseIds.isEmpty()) {
            wrapper.apply("1 = 0");
            return;
        }
        wrapper.and(w -> {
            boolean hasPrevious = false;
            if (!studentIds.isEmpty()) {
                w.in(Enrollment::getStudentId, studentIds);
                hasPrevious = true;
            }
            if (!courseIds.isEmpty()) {
                if (hasPrevious) w.or();
                w.in(Enrollment::getCourseId, courseIds);
            }
        });
    }

    private LocalDate parseDate(String value, String paramName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new BusinessException(400, paramName + " 日期格式不正确，应为 yyyy-MM-dd");
        }
    }

    /** 填充报名记录中的关联名称字段 */
    private void populateNames(List<Enrollment> list) {
        if (list.isEmpty()) return;
        // 收集所有需要查询的 ID
        Set<Long> studentIds = list.stream().map(Enrollment::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> parentIds = list.stream().map(Enrollment::getParentUserId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> courseIds = list.stream().map(Enrollment::getCourseId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> classIds = list.stream().map(Enrollment::getClassId).filter(id -> id != null).collect(Collectors.toSet());
        Set<Long> auditorIds = list.stream().map(Enrollment::getAuditorId).filter(id -> id != null).collect(Collectors.toSet());

        // 历史报名可能引用已软删学员，绕过 @TableLogic 取名
        Map<Long, String> studentNames;
        if (studentIds.isEmpty()) {
            studentNames = Collections.emptyMap();
        } else {
            List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
            studentNames = raw.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> (String) m.get("name"),
                            (a, b) -> a));
        }
        Set<Long> userIds = java.util.stream.Stream.concat(parentIds.stream(), auditorIds.stream()).collect(Collectors.toSet());
        // 空集合 selectBatchIds 生成非法 "IN ()"；值映射对 null 姓名降级
        Map<Long, String> userNames = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(User::getId,
                                u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName()
                                        : (u.getUsername() != null ? u.getUsername() : "用户" + u.getId()),
                                (a, b) -> a));
        // 历史报名可能引用已软删课程/班级，绕过 @TableLogic 取名
        Map<Long, String> courseNames;
        if (courseIds.isEmpty()) {
            courseNames = Collections.emptyMap();
        } else {
            List<Map<String, Object>> rawCourse = courseMapper.selectNamesByIdsIncludeDeleted(courseIds);
            courseNames = rawCourse.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> (String) m.get("name"),
                            (a, b) -> a));
        }
        Map<Long, String> classNames;
        if (classIds.isEmpty()) {
            classNames = Collections.emptyMap();
        } else {
            List<Map<String, Object>> rawClass = classGroupMapper.selectClassNamesByIdsIncludeDeleted(classIds);
            classNames = rawClass.stream()
                    .collect(Collectors.toMap(
                            m -> ((Number) m.get("id")).longValue(),
                            m -> (String) m.get("class_name"),
                            (a, b) -> a));
        }

        for (Enrollment e : list) {
            e.setStudentName(studentNames.getOrDefault(e.getStudentId(), ""));
            e.setParentName(userNames.getOrDefault(e.getParentUserId(), ""));
            e.setCourseName(courseNames.getOrDefault(e.getCourseId(), ""));
            e.setClassName(classNames.getOrDefault(e.getClassId(), ""));
            e.setAuditorName(e.getAuditorId() != null ? userNames.getOrDefault(e.getAuditorId(), "") : "");
        }
    }

    @Override
    public Enrollment getById(Long id) {
        return enrollmentMapper.selectById(id);
    }

    @Override
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Enrollment create(Enrollment enrollment) {
        if (enrollment.getStudentId() == null) throw new BusinessException(400, "学员ID不能为空");
        if (enrollment.getCourseId() == null) throw new BusinessException(400, "课程ID不能为空");

        // 校验学员是否存在
        com.pzhu.eduadmin.modules.student.entity.Student student =
                studentMapper.selectById(enrollment.getStudentId());
        if (student == null) {
            throw new BusinessException(404, "学员不存在");
        }
        // 已退班学员（status=4）不允许再报名
        if (student.getStatus() != null && student.getStatus() == 4) {
            throw new BusinessException(409, "该学员已退班，无法报名");
        }
        // 校验课程是否存在且启用（与_PARENT路径对齐，禁止报名已下架课程）
        Course course = courseMapper.selectById(enrollment.getCourseId());
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        if (course.getStatus() == null || course.getStatus() != 1) {
            throw new BusinessException(409, "该课程已下架，无法报名");
        }
        // 校验 classId 归属于 courseId
        if (enrollment.getClassId() != null) {
            ClassGroup classGroup = classGroupMapper.selectById(enrollment.getClassId());
            if (classGroup == null) {
                throw new BusinessException(404, "班级不存在");
            }
            if (!enrollment.getCourseId().equals(classGroup.getCourseId())) {
                throw new BusinessException(400, "该班级不属于所选课程");
            }
            // 与 transferStudent 对齐，仅允许报入开放班级
            if (classGroup.getStatus() == null || classGroup.getStatus() != 1) {
                throw new BusinessException(409, "该班级未开放，无法报名");
            }
            // 班级容量校验：与缴费/转班口径一致，避免线索转正绕过容量限制
            if (classGroup.getMaxStudentCount() != null && classGroup.getMaxStudentCount() > 0) {
                // INC-31：名额占用 = 在班学员 + 已审核通过但还没缴费（status=1/2）的报名，
                // 否则可以先批量提交报名「占位」，等别人报满后自己再缴费，把班级超卖。
                long activeCount = countOccupiedSeats(enrollment.getClassId(), enrollment.getStudentId());
                if (activeCount >= classGroup.getMaxStudentCount()) {
                    throw new BusinessException(409, "该班级已满员（" + classGroup.getMaxStudentCount() + "人），无法报名");
                }
            }
        }

        // 时间冲突检测：检查学员已报名班级与目标班级是否存在排课时间重叠
        if (enrollment.getClassId() != null) {
            checkTimeConflict(enrollment.getStudentId(), enrollment.getClassId());
        }

        Long existCount = enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getStudentId, enrollment.getStudentId())
                .eq(Enrollment::getCourseId, enrollment.getCourseId())
                // 排除终态（已拒绝、已失效、已退费、已撤回），其余均不可重复报名。
                // INC-71：新增的 7-已撤回必须一并排除，否则家长撤回后反而永远报不上这门课。
                .notIn(Enrollment::getStatus, List.of(4, 5, 6, 7)));
        if (existCount > 0) {
            throw new BusinessException(409, "该学员已有此课程的报名记录（含待审核），不可重复报名");
        }

        // 捕获唯一约束冲突，防止并发请求绕过重复检查（TOCTOU）
        try {
            enrollmentMapper.insert(enrollment);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该学员已有此课程的报名记录（含待审核），不可重复报名");
        }
        return enrollment;
    }

    @Override
    public Enrollment update(Enrollment enrollment) {
        enrollmentMapper.updateById(enrollment);
        return enrollmentMapper.selectById(enrollment.getId());
    }

    @Override
    public void updateClassId(Long id, Long classId) {
        // INC-15：改班必须校验目标班存在、属于同课程、处于开班状态、且未满员，
        // 否则已审核报名可被随意挪进已结课/已满班级（后续缴费、点名、课时全乱）
        Enrollment enrollment = enrollmentMapper.selectById(id);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        if (classId == null) {
            throw new BusinessException(400, "班级ID不能为空");
        }
        ClassGroup target = classGroupMapper.selectById(classId);
        if (target == null) {
            throw new BusinessException(404, "目标班级不存在");
        }
        if (enrollment.getCourseId() != null && target.getCourseId() != null
                && !enrollment.getCourseId().equals(target.getCourseId())) {
            throw new BusinessException(400, "目标班级不属于该报名课程，无法改班");
        }
        if (target.getStatus() != null && target.getStatus() != 1) {
            throw new BusinessException(409, "目标班级非开班状态，无法改班");
        }
        // 目标班已在该班则视为幂等成功
        if (classId.equals(enrollment.getClassId())) {
            return;
        }
        // INC-31：与报名同口径，把「已通过待缴」的留位算进名额
        long activeCount = countOccupiedSeats(classId, enrollment.getStudentId());
        int maxCount = Integer.valueOf(1).equals(target.getClassType())
                ? 1
                : (target.getMaxStudentCount() != null ? target.getMaxStudentCount() : 0);
        if (maxCount > 0 && activeCount >= maxCount) {
            throw new BusinessException(409, Integer.valueOf(1).equals(target.getClassType())
                    ? "目标班级为1对1班型，仅允许1名在班学员，无法改班"
                    : "目标班级已满，无法改班");
        }
        // 仅更新 classId，避免 updateById 覆盖并发修改的其他字段；
        // V52：带原状态条件，防止并发审核把待审核/待缴费报名改成已完成/已驳回后仍被改班
        LambdaUpdateWrapper<Enrollment> classUpdate = new LambdaUpdateWrapper<Enrollment>()
                .eq(Enrollment::getId, id)
                .set(Enrollment::getClassId, classId);
        if (enrollment.getStatus() == null) {
            classUpdate.isNull(Enrollment::getStatus);
        } else {
            classUpdate.eq(Enrollment::getStatus, enrollment.getStatus());
        }
        int classRows = enrollmentMapper.update(null, classUpdate);
        if (classRows == 0) {
            throw new BusinessException(409, "报名状态已变更，请刷新后重试");
        }
    }

    /**
     * 计算班级已占用的名额（INC-31）。
     *
     * <p>= 在班学员（class_student status=1）∪ 该班已提交但未缴费的报名（enrollment status=1/2）
     * 的学员去重集合；排除 excludeStudentId（本人续报/改班不占新座位）。</p>
     */
    private long countOccupiedSeats(Long classId, Long excludeStudentId) {
        if (classId == null) {
            return 0;
        }
        java.util.Set<Long> occupied = new java.util.HashSet<>();
        classStudentMapper.selectList(new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, classId)
                        .eq(ClassStudent::getStatus, 1))
                .stream().map(ClassStudent::getStudentId).filter(java.util.Objects::nonNull)
                .forEach(occupied::add);
        enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getClassId, classId)
                        .in(Enrollment::getStatus, List.of(1, 2)))
                .stream().map(Enrollment::getStudentId).filter(java.util.Objects::nonNull)
                .forEach(occupied::add);
        if (excludeStudentId != null) {
            occupied.remove(excludeStudentId);
        }
        return occupied.size();
    }

    @Override
    public void validateClassBelongsToCourse(Long classId, Long courseId) {
        // 校验班级归属于课程
        ClassGroup classGroup = classGroupMapper.selectById(classId);
        if (classGroup == null) {
            throw new BusinessException(404, "班级不存在");
        }
        if (!courseId.equals(classGroup.getCourseId())) {
            throw new BusinessException(400, "该班级不属于所选课程");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public boolean delete(Long id) {
        // 先加载报名记录并校验状态
        Enrollment enrollment = enrollmentMapper.selectById(id);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        if (enrollment.getStatus() != null && (enrollment.getStatus() == 2 || enrollment.getStatus() == 3)) {
            throw new BusinessException(409, "已通过/在读的报名记录不可删除，请先办理退费或退班");
        }
        // 检查是否有关联的财务记录
        Long paymentCount = paymentRecordMapper.selectCount(
                new LambdaQueryWrapper<PaymentRecord>().eq(PaymentRecord::getEnrollmentId, id));
        if (paymentCount > 0) {
            throw new BusinessException(409, "该报名已有缴费记录，无法删除");
        }
        Long refundCount = refundRecordMapper.selectCount(
                new LambdaQueryWrapper<RefundRecord>().eq(RefundRecord::getEnrollmentId, id));
        if (refundCount > 0) {
            throw new BusinessException(409, "该报名已有退费记录，无法删除");
        }
        // V52：删除条件纳入读取时的 status，避免并发审核通过/缴费后把有效报名删掉
        LambdaQueryWrapper<Enrollment> deleteWrapper = new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getId, id);
        if (enrollment.getStatus() == null) {
            deleteWrapper.isNull(Enrollment::getStatus);
        } else {
            deleteWrapper.eq(Enrollment::getStatus, enrollment.getStatus());
        }
        boolean deleted = enrollmentMapper.delete(deleteWrapper) > 0;
        if (!deleted) {
            throw new BusinessException(409, "报名状态已变更，请刷新后重试");
        }
        if (enrollment.getClassId() != null) {
            // 置 status=3（已退出）而非逻辑删除，保留记录供流失统计（与 removeStudentFromClass 一致）。
            // deleteById/@TableLogic 会隐藏记录，导致按 status=3 计数的流失统计永远漏计。
            classStudentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<ClassStudent>()
                    .eq(ClassStudent::getClassId, enrollment.getClassId())
                    .eq(ClassStudent::getStudentId, enrollment.getStudentId())
                    .eq(ClassStudent::getStatus, 1)
                    .set(ClassStudent::getStatus, 3)
                    // update(null, wrapper) 不触发 MetaObjectHandler 自动填充，需显式刷新 update_time，
                    // 否则流失统计按 status=3 AND update_time 区间计数时会漏计本次退班。
                    .set(ClassStudent::getUpdateTime, LocalDateTime.now())
                    .set(ClassStudent::getLeaveTime, LocalDateTime.now()));
        }
        if (deleted) {
            // V43：删除报名时同步终止该报名下未终止的合同，避免报名已删除而合同仍生效
            try {
                List<EnrollmentContract> contracts = contractMapper.selectList(
                        new LambdaQueryWrapper<EnrollmentContract>()
                                .eq(EnrollmentContract::getEnrollmentId, id)
                                .ne(EnrollmentContract::getStatus, 4));
                for (EnrollmentContract contract : contracts) {
                    String suffix = "报名记录已删除，合同自动终止";
                    int rows = contractMapper.update(null, new LambdaUpdateWrapper<EnrollmentContract>()
                            .eq(EnrollmentContract::getId, contract.getId())
                            .ne(EnrollmentContract::getStatus, 4)
                            .set(EnrollmentContract::getStatus, 4)
                            .set(EnrollmentContract::getRemark,
                                    contract.getRemark() == null || contract.getRemark().isBlank()
                                            ? suffix : contract.getRemark() + "；" + suffix));
                    if (rows > 0) {
                        operationLogService.log("报名合同", "删除报名自动终止合同（合同ID="
                                + contract.getId() + "，报名ID=" + id + "）",
                                "ENROLLMENT_CONTRACT", contract.getId());
                    }
                }
            } catch (Exception e) {
                log.warn("删除报名终止合同失败: enrollmentId={}, {}", id, e.getMessage());
            }
            try {
                operationLogService.log("报名管理", "删除报名记录（学员=" + nameResolver.getStudentName(enrollment.getStudentId())
                        + "，id=" + id + "）");
            } catch (Exception e) {
                log.warn("操作日志记录失败: {}", e.getMessage());
            }
        }
        return deleted;
    }

    @Override
    public Page<Enrollment> pageByParentUserId(Long parentUserId, int pageNum, int pageSize) {
        Page<Enrollment> page = enrollmentMapper.selectPage(
                new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Enrollment>().eq(Enrollment::getParentUserId, parentUserId)
                        .orderByDesc(Enrollment::getCreateTime));
        populateNames(page.getRecords());
        return page;
    }

    @Override
    public Page<Enrollment> pageByParentUserId(Long parentUserId, Long studentId, int pageNum, int pageSize) {
        List<Long> boundIds = null;
        if (studentId != null) {
            assertParentBound(parentUserId, studentId);
        } else {
            // 默认拉“全部报名”时也只返回当前仍绑定学员的记录，避免解绑后继续看到历史学员报名
            boundIds = boundStudentIds(parentUserId);
            if (boundIds.isEmpty()) {
                Page<Enrollment> empty = new Page<>(pageNum, pageSize);
                empty.setRecords(Collections.emptyList());
                empty.setTotal(0);
                return empty;
            }
        }
        LambdaQueryWrapper<Enrollment> wrapper = new LambdaQueryWrapper<Enrollment>()
                .eq(Enrollment::getParentUserId, parentUserId)
                .orderByDesc(Enrollment::getCreateTime);
        if (studentId != null) {
            wrapper.eq(Enrollment::getStudentId, studentId);
        } else {
            wrapper.in(Enrollment::getStudentId, boundIds);
        }
        Page<Enrollment> page = enrollmentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateNames(page.getRecords());
        return page;
    }

    /** 查询家长当前仍绑定的学员 ID 列表。 */
    private List<Long> boundStudentIds(Long parentUserId) {
        if (parentUserId == null || parentStudentMapper == null) {
            return Collections.emptyList();
        }
        List<ParentStudent> bindings = parentStudentMapper.selectList(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .select(ParentStudent::getStudentId));
        if (bindings == null || bindings.isEmpty()) {
            return Collections.emptyList();
        }
        return bindings.stream().map(ParentStudent::getStudentId)
                .filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** V43：解绑后的家长不能再查看/撤回该学员的报名单。 */
    private void assertParentBound(Long parentUserId, Long studentId) {
        if (parentUserId == null || studentId == null || parentStudentMapper == null) {
            return;
        }
        Long bound = parentStudentMapper.selectCount(new LambdaQueryWrapper<ParentStudent>()
                .eq(ParentStudent::getParentUserId, parentUserId)
                .eq(ParentStudent::getStudentId, studentId));
        if (bound == null || bound == 0) {
            throw new BusinessException(403, "您已与该学员解绑，无权访问或操作该学员的报名");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Enrollment audit(Long id, Integer status, Long auditorId, String remark) {
        Enrollment enrollment = enrollmentMapper.selectById(id);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        if (enrollment.getStatus() != 1) {
            throw new BusinessException(409, "非待审核状态的报名不可审核");
        }
        if (status != 2 && status != 4) {
            throw new BusinessException(400, "无效的审核状态，仅支持 2-通过 或 4-驳回");
        }
        if (status == 2 && enrollment.getClassId() != null) {
            ClassGroup target = classGroupMapper.selectByIdForUpdate(enrollment.getClassId());
            if (target == null) {
                target = classGroupMapper.selectById(enrollment.getClassId());
            }
            if (target == null) {
                throw new BusinessException(404, "目标班级不存在");
            }
            if (target.getStatus() != null && !Integer.valueOf(1).equals(target.getStatus())) {
                throw new BusinessException(409, "目标班级已关闭，无法审核通过");
            }
            long active = countOccupiedSeats(enrollment.getClassId(), enrollment.getStudentId());
            int max = Integer.valueOf(1).equals(target.getClassType()) ? 1
                    : (target.getMaxStudentCount() != null ? target.getMaxStudentCount() : 0);
            if (max > 0 && active >= max) {
                throw new BusinessException(409, "目标班级已满（容量" + max + "，含待缴费留位），请驳回或换班");
            }
        }
        // CAS 原子更新：防止并发审核
        LambdaUpdateWrapper<Enrollment> updateWrapper = new LambdaUpdateWrapper<Enrollment>()
                .eq(Enrollment::getId, id)
                .eq(Enrollment::getStatus, 1)
                .set(Enrollment::getStatus, status)
                .set(Enrollment::getAuditorId, auditorId)
                // update(null,wrapper) 不触发自动填充，显式刷新 update_time
                .set(Enrollment::getUpdateTime, LocalDateTime.now());
        // blank 备注不落库：防止调用方传空串把已有审核备注抹掉（前端通过路径原先硬传 ''）
        if (remark != null && !remark.isBlank()) {
            updateWrapper.set(Enrollment::getAuditRemark, remark);
        }
        if (status == 2) {
            updateWrapper.set(Enrollment::getHoldExpireTime,
                    LocalDateTime.now().plusHours(sysConfigService.getInt("enrollment.hold_hours", 24)));
        }
        int updated = enrollmentMapper.update(null, updateWrapper);
        if (updated == 0) {
            throw new BusinessException(409, "报名状态已变更，请刷新后重试");
        }
        enrollment.setStatus(status);
        enrollment.setAuditorId(auditorId);
        if (remark != null && !remark.isBlank()) {
            enrollment.setAuditRemark(remark);
        }
        if (status == 2) {
            enrollment.setHoldExpireTime(LocalDateTime.now()
                    .plusHours(sysConfigService.getInt("enrollment.hold_hours", 24)));
        } else {
            // INC-156：驳回即报名流程终止，收尾该报名下仍未签署的合同，
            // 否则家长会一直看到一条永远签不了（本方已加报名状态守卫）也关不掉的待签署条目。
            terminatePendingContractsQuietly(id, "报名被驳回");
        }

        // 操作日志
        String studentName = nameResolver.getStudentName(enrollment.getStudentId());
        String courseName = nameResolver.getCourseName(enrollment.getCourseId());
        try {
            operationLogService.log("报名管理", status == 2
                    ? "审核通过报名（学员=" + studentName + "，课程=" + courseName + "，id=" + id + "）"
                    : "驳回报名（学员=" + studentName + "，课程=" + courseName + "，id=" + id + "）");
        } catch (Exception e) {
            log.warn("操作日志记录失败: {}", e.getMessage());
        }

        return enrollment;
    }

    /**
     * 定时任务：每分钟扫描待缴费状态且留位已过期的报名记录，自动标记为已失效(5)
     */
    @Scheduled(fixedRate = 60000)
    public void expirePendingEnrollments() {
        try {
            List<Enrollment> expired = enrollmentMapper.selectList(
                    new LambdaQueryWrapper<Enrollment>()
                            .eq(Enrollment::getStatus, 2)
                            .lt(Enrollment::getHoldExpireTime, LocalDateTime.now())
                            .last("LIMIT 200"));
            if (expired.isEmpty()) {
                return;
            }
            // INC-19：原实现先批量把选中的行全部置 5，再逐个发「已过期」通知。
            // 但批量 UPDATE 只会命中仍为 status=2 的行——查询与更新之间刚缴完费的报名不会被改，
            // 却照样收到"报名已过期"的家长通知。改为逐条 CAS，只有真正被置为失效的才通知。
            int updated = 0;
            for (Enrollment e : expired) {
                int rows = enrollmentMapper.update(null,
                        new LambdaUpdateWrapper<Enrollment>()
                                .eq(Enrollment::getId, e.getId())
                                .eq(Enrollment::getStatus, 2)
                                .lt(Enrollment::getHoldExpireTime, LocalDateTime.now())
                                .set(Enrollment::getStatus, 5));
                if (rows == 0) {
                    continue; // 已缴费/已取消，保持原状态且不通知
                }
                updated++;
                e.setStatus(5);
                // INC-156 收尾补齐：超时未缴费失效与驳回/撤回同口径，待签署合同一并终止
                terminatePendingContractsQuietly(e.getId(), "报名超时失效");
                // 通知失败只记日志，不影响批量失效
                parentNotifyService.notifyEnrollmentExpired(e);
                try {
                    operationLogService.log("报名管理", "系统自动失效超时未缴费报名（学员="
                            + nameResolver.getStudentName(e.getStudentId()) + "，报名id=" + e.getId() + "）");
                } catch (Exception ex) {
                    log.warn("过期报名审计日志写入失败, enrollmentId={}", e.getId(), ex);
                }
            }
            if (updated > 0) {
                log.info("定时任务：过期报名记录 {} 条已标记为已失效", updated);
                evictDashboardCachesIfNeeded(updated);
            }
        } catch (Exception e) {
            log.error("定时任务 expirePendingEnrollments 执行异常", e);
        }
    }

    /**
     * INC-71：超时未审核的报名自动回收。
     *
     * <p>此前的定时任务只扫 {@code status=2}（待缴费）且依赖 {@code hold_expire_time}，
     * 而 {@code status=1}（待审核）的报名一旦被家长提交就永远停在那里：
     * 它既按 {@link #occupiedStudentCount} 占着班级名额（status in (1,2) 计入 occupied），
     * 又因「不可重复报名」校验（{@code notIn(4,5,6)}）把该学员锁死在这门课之外——
     * 教务漏审一条，就等于同时吃掉一个名额并屏蔽一位真实意向学员，且没有任何超时兜底。</p>
     *
     * <p>阈值取 sys_config 的 {@code enrollment.pending_expire_days}（默认 7 天）；
     * 置为 5-已失效后名额与重复报名限制同时释放。</p>
     */
    @Scheduled(fixedRate = 600000)
    public void expireStalePendingEnrollments() {
        try {
            int days = sysConfigService == null ? DEFAULT_PENDING_EXPIRE_DAYS
                    : sysConfigService.getInt(PENDING_EXPIRE_KEY, DEFAULT_PENDING_EXPIRE_DAYS);
            if (days <= 0) {
                return; // 配 0 或负数视为关闭该回收
            }
            LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
            List<Enrollment> stale = enrollmentMapper.selectList(new LambdaQueryWrapper<Enrollment>()
                    .eq(Enrollment::getStatus, 1)
                    .lt(Enrollment::getCreateTime, cutoff)
                    .last("LIMIT 200"));
            if (stale.isEmpty()) {
                return;
            }
            int updated = 0;
            for (Enrollment e : stale) {
                // 逐条 CAS：查询与更新之间教务刚好审核完的，不能被超时回收盖掉
                int rows = enrollmentMapper.update(null, new LambdaUpdateWrapper<Enrollment>()
                        .eq(Enrollment::getId, e.getId())
                        .eq(Enrollment::getStatus, 1)
                        .set(Enrollment::getStatus, 5)
                        .set(Enrollment::getAuditRemark, "超过 " + days + " 天未审核，系统自动关闭"));
                if (rows == 0) {
                    continue;
                }
                updated++;
                e.setStatus(5);
                // INC-156 收尾补齐：超时未审核关闭与驳回/撤回同口径，待签署合同一并终止
                terminatePendingContractsQuietly(e.getId(), "报名超时失效");
                try {
                    // INC-149：待审核超时不是「超时未缴费」，必须走专用文案
                    parentNotifyService.notifyEnrollmentReviewClosed(e, days);
                } catch (Exception ex) {
                    log.warn("超时关闭报名的家长通知失败, enrollmentId={}", e.getId(), ex);
                }
                try {
                    operationLogService.log("报名管理", "系统自动关闭超时未审核报名（学员="
                            + nameResolver.getStudentName(e.getStudentId()) + "，报名id=" + e.getId() + "）");
                } catch (Exception ex) {
                    log.warn("超时报名审计日志写入失败, enrollmentId={}", e.getId(), ex);
                }
            }
            if (updated > 0) {
                log.info("定时任务：超时未审核报名 {} 条已自动关闭并释放名额", updated);
                evictDashboardCachesIfNeeded(updated);
            }
        } catch (Exception e) {
            log.error("定时任务 expireStalePendingEnrollments 执行异常", e);
        }
    }

    /** INC-71：待审核报名超时天数配置键（默认 7 天）。 */
    static final String PENDING_EXPIRE_KEY = "enrollment.pending_expire_days";
    static final int DEFAULT_PENDING_EXPIRE_DAYS = 7;

    /**
     * INC-71：家长撤回自己提交的待审核报名。
     *
     * <p>此前家长提交报名后无法撤销，只能等教务去拒绝；而报名在待审核期间一直占着班级名额，
     * 报错了课程也退不掉，等于把名额锁在一条谁都不打算继续的流程上。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Enrollment withdrawEnrollment(Long id, Long parentUserId) {
        Enrollment enrollment = enrollmentMapper.selectById(id);
        if (enrollment == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        if (!Objects.equals(enrollment.getParentUserId(), parentUserId)) {
            throw new BusinessException(403, "无权撤回他人的报名申请");
        }
        assertParentBound(parentUserId, enrollment.getStudentId());
        if (Integer.valueOf(7).equals(enrollment.getStatus())) {
            return enrollment; // 幂等：已撤回直接返回
        }
        if (!Integer.valueOf(1).equals(enrollment.getStatus())) {
            throw new BusinessException(409, "仅待审核的报名可以撤回；已进入待缴费或已完成的，请走退费流程");
        }
        int updated = enrollmentMapper.update(null, new LambdaUpdateWrapper<Enrollment>()
                .eq(Enrollment::getId, id)
                .eq(Enrollment::getStatus, 1)
                .set(Enrollment::getStatus, 7)
                .set(Enrollment::getAuditRemark, "家长主动撤回"));
        if (updated == 0) {
            Enrollment latest = enrollmentMapper.selectById(id);
            if (latest != null && Integer.valueOf(7).equals(latest.getStatus())) {
                return latest;
            }
            throw new BusinessException(409, "报名状态已变更（可能刚被审核），请刷新后重试");
        }
        enrollment.setStatus(7);
        enrollment.setAuditRemark("家长主动撤回");
        // INC-156：撤回同理，待签署合同不应继续挂在家长端
        terminatePendingContractsQuietly(id, "家长撤回报名");
        try {
            operationLogService.log("报名管理", "家长撤回待审核报名（学员="
                    + nameResolver.getStudentName(enrollment.getStudentId())
                    + "，报名id=" + enrollment.getId() + "）");
        } catch (Exception e) {
            log.warn("撤回报名审计日志写入失败, enrollmentId={}", enrollment.getId(), e);
        }
        return enrollment;
    }

    // ======================== 时间冲突检测 ========================

    /**
     * INC-156：报名流程终止（驳回 / 家长撤回）时收尾该报名下仍未签署的合同（1-待签署 → 4-已终止）。
     *
     * <p>直接走 {@code contractMapper} 而不是注入 {@code EnrollmentContractService}，
     * 避免 报名服务 ↔ 合同服务 ↔ 合同守卫 形成循环依赖；收尾失败只告警，
     * 不回滚报名状态变更（合同残留可以人工终止，报名状态不能因为附件问题退回）。</p>
     */
    private void terminatePendingContractsQuietly(Long enrollmentId, String reason) {
        try {
            List<EnrollmentContract> pending = contractMapper.selectList(
                    new LambdaQueryWrapper<EnrollmentContract>()
                            .eq(EnrollmentContract::getEnrollmentId, enrollmentId)
                            .eq(EnrollmentContract::getStatus, 1));
            for (EnrollmentContract contract : pending) {
                String suffix = "报名流程终止，待签署合同自动终止：" + reason;
                int rows = contractMapper.update(null, new LambdaUpdateWrapper<EnrollmentContract>()
                        .eq(EnrollmentContract::getId, contract.getId())
                        .eq(EnrollmentContract::getStatus, 1)
                        .set(EnrollmentContract::getStatus, 4)
                        .set(EnrollmentContract::getRemark, contract.getRemark() == null || contract.getRemark().isBlank()
                                ? suffix : contract.getRemark() + "；" + suffix));
                if (rows > 0) {
                    operationLogService.log("报名合同", "报名流程终止自动终止待签署合同（合同ID="
                            + contract.getId() + "，报名ID=" + enrollmentId + "，原因=" + reason + "）",
                            "ENROLLMENT_CONTRACT", contract.getId());
                }
            }
        } catch (Exception e) {
            log.warn("收尾待签署合同失败: enrollmentId={}, {}", enrollmentId, e.getMessage());
        }
    }

    /**
     * 检测学员已报名班级与目标班级是否存在排课时间冲突（用于报名准入校验）。
     * 基于 schedule_lesson 的未来具体日期+时间段进行比对。
     * 若有冲突则直接抛 BusinessException(409)。
     */
    public void checkTimeConflict(Long studentId, Long targetClassId) {
        Map<String, Object> conflict = detectTimeConflict(studentId, targetClassId);
        if (conflict != null) {
            throw new BusinessException(409, (String) conflict.get("description"));
        }
    }

    /**
     * 检测时间冲突（返回详情 Map，供报名校验和前端预览共用）。
     * @return null=无冲突，否则返回 {description, conflictClassName, conflictDetail} 的 Map
     */
    public Map<String, Object> detectTimeConflict(Long studentId, Long targetClassId) {
        if (targetClassId == null) return null;

        // 1. 取学员所有活跃报名（排除终态：已拒绝/已失效/已退费）
        List<Enrollment> activeList = enrollmentMapper.selectList(
                new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getStudentId, studentId)
                        .in(Enrollment::getStatus, List.of(1, 2, 3))
                        .isNotNull(Enrollment::getClassId));

        Set<Long> enrolledClassIds = activeList.stream()
                .map(Enrollment::getClassId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (enrolledClassIds.isEmpty()) return null;

        // 2. 把 targetClassId 也纳入批量查询
        Set<Long> allClassIds = new HashSet<>(enrolledClassIds);
        allClassIds.add(targetClassId);

        LocalDate today = LocalDate.now();
        LocalDate horizon = today.plusWeeks(8);

        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, allClassIds)
                        .eq(ScheduleLesson::getStatus, 1)
                        .between(ScheduleLesson::getLessonDate, today, horizon));

        // 3. 按 classId → lessonDate 分组
        Map<Long, Map<LocalDate, List<ScheduleLesson>>> grouped = lessons.stream()
                .collect(Collectors.groupingBy(ScheduleLesson::getClassId,
                        Collectors.groupingBy(ScheduleLesson::getLessonDate)));

        Map<Long, String> classNames = loadClassNames(allClassIds);

        // 目标班级的课次
        Map<LocalDate, List<ScheduleLesson>> targetSlots =
                grouped.getOrDefault(targetClassId, Collections.emptyMap());

        // 4. 逐一比对已报名班级
        for (Long enrolledClassId : enrolledClassIds) {
            // 跳过目标班级自身，避免学员"已报名该班级"时把自己的课次和自己比对，
            // overlap(同一时段) 恒为 true 会误报"自我冲突"
            if (enrolledClassId.equals(targetClassId)) continue;
            Map<LocalDate, List<ScheduleLesson>> existingSlots = grouped.get(enrolledClassId);
            if (existingSlots == null) continue;

            for (Map.Entry<LocalDate, List<ScheduleLesson>> targetEntry : targetSlots.entrySet()) {
                LocalDate date = targetEntry.getKey();
                List<ScheduleLesson> existingLessons = existingSlots.get(date);
                if (existingLessons == null) continue;

                for (ScheduleLesson ns : targetEntry.getValue()) {
                    for (ScheduleLesson es : existingLessons) {
                        if (overlap(ns.getStartTime(), ns.getEndTime(),
                                    es.getStartTime(), es.getEndTime())) {
                            String conflictName = classNames.getOrDefault(enrolledClassId, "未知班级");
                            String detail = dayOfWeekLabel(date.getDayOfWeek()) + " "
                                    + es.getStartTime() + "-" + es.getEndTime()
                                    + " 与 " + ns.getStartTime() + "-" + ns.getEndTime() + " 重叠";
                            String description = "该学员已报名[" + conflictName + "]，上课时间冲突：" + detail;
                            Map<String, Object> result = new HashMap<>();
                            result.put("description", description);
                            result.put("conflictClassName", conflictName);
                            result.put("conflictDetail", detail);
                            return result;
                        }
                    }
                }
            }
        }
        return null;
    }

    @Override
    public List<ParentClassVO> listParentCourseClasses(Long courseId) {
        List<ClassGroup> classes = courseMapper.selectClassGroupsByCourseId(courseId);
        if (classes.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> teacherIds = classes.stream()
                .map(ClassGroup::getTeacherId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, User> teacherMap = teacherIds.isEmpty()
                ? Collections.emptyMap()
                : userMapper.selectBatchIds(teacherIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity(), (left, right) -> left));
        Map<Long, String> teacherNameMap = teacherMap.isEmpty()
                ? Collections.emptyMap()
                : teacherMap.values().stream()
                        .collect(Collectors.toMap(User::getId,
                                user -> user.getRealName() != null && !user.getRealName().isBlank()
                                        ? user.getRealName()
                                        : (user.getUsername() != null ? user.getUsername() : ""),
                                (left, right) -> left));

        // 仅在职且开启对外展示的教师向家长展示公开档案
        List<User> publicTeachers = teacherMap.values().stream()
                .filter(teacherPublicProfileService::isPublic)
                .toList();
        if (!publicTeachers.isEmpty()) {
            userService.fillTeachersSpecialties(publicTeachers);
        }
        Map<Long, User> publicTeacherMap = publicTeachers.stream()
                .collect(Collectors.toMap(User::getId, Function.identity(), (left, right) -> left));

        List<Long> classIds = classes.stream().map(ClassGroup::getId).toList();
        Map<Long, Long> studentCountMap = classStudentMapper.selectList(
                        new LambdaQueryWrapper<ClassStudent>()
                                .in(ClassStudent::getClassId, classIds)
                                .eq(ClassStudent::getStatus, 1))
                .stream()
                .collect(Collectors.groupingBy(ClassStudent::getClassId, Collectors.counting()));
        Map<Long, String> scheduleSummaryMap = summarizeSchedules(classIds);

        return classes.stream().map(classGroup -> {
            ParentClassVO result = new ParentClassVO();
            result.setId(classGroup.getId());
            result.setClassName(classGroup.getClassName());
            result.setTeacherId(classGroup.getTeacherId());
            result.setTeacherName(teacherNameMap.getOrDefault(classGroup.getTeacherId(), "未指定"));
            User publicTeacher = classGroup.getTeacherId() == null ? null : publicTeacherMap.get(classGroup.getTeacherId());
            result.setTeacherPublic(publicTeacher != null);
            if (publicTeacher != null) {
                result.setTeacherAvatarUrl(publicTeacher.getTeacherAvatarUrl());
                result.setTeacherYears(publicTeacher.getTeacherYears());
                result.setTeacherEducation(publicTeacher.getTeacherEducation());
                result.setTeacherQualification(publicTeacher.getTeacherQualification());
                result.setTeacherStyle(publicTeacher.getTeacherStyle());
                result.setTeacherHonors(publicTeacher.getTeacherHonors());
                result.setTeacherBio(publicTeacher.getTeacherBio());
                if (publicTeacher.getSpecialties() != null) {
                    result.setTeacherSpecialties(publicTeacher.getSpecialties().stream()
                            .map(Course::getName)
                            .filter(Objects::nonNull)
                            .collect(Collectors.joining("、")));
                }
            }
            result.setStartDate(classGroup.getStartDate());
            result.setMaxStudentCount(classGroup.getMaxStudentCount() == null ? 0 : classGroup.getMaxStudentCount());
            result.setCurrentStudentCount(studentCountMap.getOrDefault(classGroup.getId(), 0L).intValue());
            result.setStatus(classGroup.getStatus());
            result.setScheduleSummary(scheduleSummaryMap.getOrDefault(classGroup.getId(), "课次待定"));
            return result;
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ParentEnrollmentSnapshotVO getParentEnrollmentSnapshot(Long parentUserId, Long studentId) {
        if (studentId == null) {
            throw new BusinessException(400, "学员ID不能为空");
        }
        assertParentStudentBinding(parentUserId, studentId);

        LocalDateTime snapshotAt = LocalDateTime.now(parentSnapshotClock);
        LocalDateTime snapshotExpiresAt = snapshotAt.plus(PARENT_SNAPSHOT_TTL);
        String versionToken = "v1-" + UUID.randomUUID();
        List<ParentEnrollmentSnapshotVO.CourseDecision> decisions = buildParentEnrollmentDecisions(studentId);
        parentSnapshotRecords.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(snapshotAt));
        parentSnapshotRecords.put(versionToken, new ParentSnapshotRecord(
                parentUserId,
                studentId,
                snapshotExpiresAt,
                snapshotFingerprint(decisions)));
        return new ParentEnrollmentSnapshotVO(
                studentId,
                snapshotAt,
                snapshotExpiresAt,
                versionToken,
                decisions);
    }

    private List<ParentEnrollmentSnapshotVO.CourseDecision> buildParentEnrollmentDecisions(Long studentId) {
        List<Course> courses = courseMapper.selectList(
                new LambdaQueryWrapper<Course>()
                        .eq(Course::getStatus, 1)
                        .orderByAsc(Course::getId));
        if (courses.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, Enrollment> activeEnrollmentByCourse = enrollmentMapper.selectList(
                        new LambdaQueryWrapper<Enrollment>()
                                .eq(Enrollment::getStudentId, studentId)
                                .notIn(Enrollment::getStatus, List.of(4, 5, 6, 7)) // INC-71：7-已撤回同为终态
                                .orderByDesc(Enrollment::getCreateTime))
                .stream()
                .filter(enrollment -> enrollment.getCourseId() != null)
                .collect(Collectors.toMap(
                        Enrollment::getCourseId,
                        Function.identity(),
                        (first, ignored) -> first,
                        LinkedHashMap::new));

        return courses.stream().map(course -> {
            List<ParentClassVO> classes = listParentCourseClasses(course.getId());
            List<ClassConflictVO> conflicts = classes.stream()
                    .map(parentClass -> toClassConflict(studentId, parentClass))
                    .filter(Objects::nonNull)
                    .toList();
            Enrollment activeEnrollment = activeEnrollmentByCourse.get(course.getId());
            LocalDateTime holdExpireTime = activeEnrollment == null ? null : activeEnrollment.getHoldExpireTime();
            return new ParentEnrollmentSnapshotVO.CourseDecision(
                    course,
                    activeEnrollment != null,
                    activeEnrollment == null ? null : activeEnrollment.getStatus(),
                    holdExpireTime,
                    holdExpireTime != null && holdExpireTime.isBefore(LocalDateTime.now(parentSnapshotClock)),
                    classes.size(),
                    classes,
                    conflicts);
        }).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Enrollment createParentEnrollmentFromSnapshot(
            Long parentUserId, Enrollment enrollment, String versionToken) {
        if (enrollment == null || enrollment.getStudentId() == null
                || enrollment.getCourseId() == null || enrollment.getClassId() == null) {
            throw new BusinessException(400, "学员、课程和班级不能为空");
        }
        if (versionToken == null || versionToken.isBlank()) {
            throw new BusinessException(409, "报名快照已失效或过期，请刷新后重试");
        }
        // V52：原子消费快照令牌（get+remove 合并为一次 remove），
        // 并发双击时只有一个请求能拿到记录，另一个得到 null 并返回 409，不会重复生成待审报名
        ParentSnapshotRecord snapshotRecord = parentSnapshotRecords.remove(versionToken);
        LocalDateTime now = LocalDateTime.now(parentSnapshotClock);
        if (snapshotRecord == null || !snapshotRecord.expiresAt().isAfter(now)) {
            throw new BusinessException(409, "报名快照已失效或过期，请刷新后重试");
        }
        if (!Objects.equals(snapshotRecord.parentUserId(), parentUserId)
                || !Objects.equals(snapshotRecord.studentId(), enrollment.getStudentId())) {
            throw new BusinessException(403, "无权使用该报名快照");
        }
        assertParentStudentBinding(parentUserId, enrollment.getStudentId());

        List<ParentEnrollmentSnapshotVO.CourseDecision> currentDecisions =
                buildParentEnrollmentDecisions(enrollment.getStudentId());
        if (!snapshotRecord.fingerprint().equals(snapshotFingerprint(currentDecisions))) {
            throw new BusinessException(409, "报名快照状态已变化，请刷新后重试");
        }

        ParentEnrollmentSnapshotVO.CourseDecision courseDecision = currentDecisions.stream()
                .filter(decision -> Objects.equals(decision.getCourse().getId(), enrollment.getCourseId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(409, "课程状态已变化，请刷新后重试"));
        if (courseDecision.isEnrolled()) {
            throw new BusinessException(409, "该学员已有此课程的报名记录");
        }
        ParentClassVO targetClass = courseDecision.getClasses().stream()
                .filter(parentClass -> Objects.equals(parentClass.getId(), enrollment.getClassId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(409, "班级状态已变化，请刷新后重试"));
        if (targetClass.getMaxStudentCount() != null && targetClass.getMaxStudentCount() > 0
                && targetClass.getCurrentStudentCount() >= targetClass.getMaxStudentCount()) {
            throw new BusinessException(409, "班级已满，请刷新后选择其他班级");
        }
        if (courseDecision.getConflicts().stream()
                .anyMatch(conflict -> Objects.equals(conflict.getClassId(), enrollment.getClassId()))) {
            throw new BusinessException(409, "上课时间冲突，请刷新后选择其他班级");
        }

        Enrollment created = create(enrollment);
        return created;
    }

    private void assertParentStudentBinding(Long parentUserId, Long studentId) {
        Long bindingCount = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (bindingCount == 0) {
            throw new BusinessException(403, "无权查看该学员报名信息");
        }
    }

    private String snapshotFingerprint(List<ParentEnrollmentSnapshotVO.CourseDecision> decisions) {
        StringBuilder fingerprint = new StringBuilder();
        for (ParentEnrollmentSnapshotVO.CourseDecision decision : decisions) {
            Course course = decision.getCourse();
            appendFingerprint(fingerprint, course.getId(), course.getName(), course.getCategory(),
                    course.getTotalLessons(), course.getLessonDuration(), course.getPrice(), course.getStatus(),
                    decision.isEnrolled(), decision.getActiveEnrollmentStatus(),
                    decision.getHoldExpireTime(), decision.isHoldExpired());
            for (ParentClassVO parentClass : decision.getClasses()) {
                appendFingerprint(fingerprint, parentClass.getId(), parentClass.getClassName(),
                        parentClass.getTeacherId(), parentClass.getTeacherName(), parentClass.getStartDate(),
                        parentClass.getMaxStudentCount(), parentClass.getCurrentStudentCount(),
                        parentClass.getStatus(), parentClass.getScheduleSummary());
            }
            for (ClassConflictVO conflict : decision.getConflicts()) {
                appendFingerprint(fingerprint, conflict.getClassId(), conflict.getClassName(),
                        conflict.getConflictClassName(), conflict.getDescription());
            }
        }
        return fingerprint.toString();
    }

    private void appendFingerprint(StringBuilder fingerprint, Object... values) {
        for (Object value : values) {
            String text = Objects.toString(value, "<null>");
            fingerprint.append(text.length()).append(':').append(text).append('|');
        }
        fingerprint.append(';');
    }

    private record ParentSnapshotRecord(
            Long parentUserId,
            Long studentId,
            LocalDateTime expiresAt,
            String fingerprint) {
    }

    private ClassConflictVO toClassConflict(Long studentId, ParentClassVO targetClass) {
        Map<String, Object> conflict = detectTimeConflict(studentId, targetClass.getId());
        if (conflict == null) {
            return null;
        }
        return new ClassConflictVO(
                targetClass.getId(),
                targetClass.getClassName(),
                (String) conflict.get("conflictClassName"),
                (String) conflict.get("conflictDetail"));
    }

    private Map<Long, String> summarizeSchedules(List<Long> classIds) {
        if (classIds.isEmpty()) {
            return Collections.emptyMap();
        }
        LocalDate today = LocalDate.now();
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .eq(ScheduleLesson::getStatus, 1)
                        .between(ScheduleLesson::getLessonDate, today, today.plusWeeks(8))
                        .orderByAsc(ScheduleLesson::getClassId, ScheduleLesson::getLessonDate,
                                ScheduleLesson::getStartTime));
        Map<Long, List<ScheduleLesson>> grouped = lessons.stream()
                .collect(Collectors.groupingBy(ScheduleLesson::getClassId));

        DateTimeFormatter timeFormat = DateTimeFormatter.ofPattern("HH:mm");
        Map<Long, String> summaries = new HashMap<>();
        for (Map.Entry<Long, List<ScheduleLesson>> entry : grouped.entrySet()) {
            List<ScheduleLesson> classLessons = entry.getValue();
            Set<DayOfWeek> days = classLessons.stream()
                    .limit(3)
                    .map(lesson -> lesson.getLessonDate().getDayOfWeek())
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            String dayDescription = days.stream()
                    .map(EnrollmentServiceImpl::dayOfWeekLabel)
                    .collect(Collectors.joining("/"));
            ScheduleLesson first = classLessons.get(0);
            String timeDescription = first.getStartTime() != null && first.getEndTime() != null
                    ? first.getStartTime().format(timeFormat) + "-" + first.getEndTime().format(timeFormat)
                    : "时间待定";
            summaries.put(entry.getKey(), dayDescription + " " + timeDescription);
        }
        return summaries;
    }

    /**
     * 批量加载班级名称，无 classId 报名时跳过
     */
    private Map<Long, String> loadClassNames(Set<Long> classIds) {
        if (classIds.isEmpty()) return Collections.emptyMap();
        List<Map<String, Object>> raw = classGroupMapper.selectClassNamesByIdsIncludeDeleted(classIds);
        return raw.stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> (String) m.get("class_name"),
                        (a, b) -> a));
    }

    /** 两个时间段是否重叠（不含端点相接，即 10:00 结束 vs 10:00 开始不算冲突） */
    private boolean overlap(LocalTime s1, LocalTime e1, LocalTime s2, LocalTime e2) {
        // 任一时间缺失（历史课次可能未填时间）时视为不冲突，避免 NPE 中断家长端冲突检测
        if (s1 == null || e1 == null || s2 == null || e2 == null) return false;
        return s1.isBefore(e2) && s2.isBefore(e1);
    }

    private static String dayOfWeekLabel(DayOfWeek dow) {
        return switch (dow) {
            case MONDAY -> "周一";
            case TUESDAY -> "周二";
            case WEDNESDAY -> "周三";
            case THURSDAY -> "周四";
            case FRIDAY -> "周五";
            case SATURDAY -> "周六";
            case SUNDAY -> "周日";
        };
    }
}
