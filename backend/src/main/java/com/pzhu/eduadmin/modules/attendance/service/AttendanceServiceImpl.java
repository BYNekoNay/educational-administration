package com.pzhu.eduadmin.modules.attendance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.common.QueryHelper;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractGuard;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ReminderService;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AttendanceServiceImpl implements AttendanceService {

    private final AttendanceMapper attendanceMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassroomMapper classroomMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassGroupMapper classGroupMapper;
    private final CourseMapper courseMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final LessonFlowMapper lessonFlowMapper;
    private final OperationLogService operationLogService;
    private final EntityNameResolver nameResolver;
    private final StudentMapper studentMapper;
    private final UserMapper userMapper;

    /** 提醒服务为可选依赖，便于单元测试；生产环境由 Spring 注入。 */
    @Autowired(required = false)
    private ReminderService reminderService;

    /** 结课考勤待补录评估（可选依赖，避免与排课模块产生测试耦合）。 */
    @Autowired(required = false)
    private LessonCompletionService lessonCompletionService;

    /** 薪资复核提醒（可选依赖）。 */
    @Autowired(required = false)
    private TeacherSalaryMapper teacherSalaryMapper;

    @Autowired(required = false)
    private NotificationService notificationService;

    /** INC-104：课时返还（改判/删除/调课回冲）需要告知家长，可选依赖便于单测。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.ParentNotifyService parentNotifyService;

    /** 合同强约束（开关默认关闭；单测环境为 null 时跳过）。 */
    @Autowired(required = false)
    private EnrollmentContractGuard contractGuard;

    /** INC-73/89：按课次日期还原当日名册 + 追加补课插班学员（单测环境为 null 时退回当前在班口径）。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.statistics.service.AttendanceRateCalculator attendanceRateCalculator;

    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupLessonMapper;

    private static final Map<String, SFunction<Attendance, ?>> ATTENDANCE_SORT_MAP = Map.of(
            "id", Attendance::getId,
            "checkTime", Attendance::getCheckTime,
            "status", Attendance::getStatus
    );

    @Override
    public Page<Attendance> page(int pageNum, int pageSize, String sortField, String sortOrder) {
        return page(pageNum, pageSize, sortField, sortOrder, null);
    }

    @Override
    public Page<Attendance> page(int pageNum, int pageSize, String sortField, String sortOrder, Long lessonId) {
        LambdaQueryWrapper<Attendance> wrapper = new LambdaQueryWrapper<>();
        if (lessonId != null) {
            wrapper.eq(Attendance::getLessonId, lessonId);
        }
        QueryHelper.applySort(wrapper, sortField, sortOrder, ATTENDANCE_SORT_MAP, () -> wrapper.orderByDesc(Attendance::getCheckTime));
        Page<Attendance> page = attendanceMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateAttendanceNames(page.getRecords());
        return page;
    }

    /** 填充考勤记录的关联名称 */
    private void populateAttendanceNames(List<Attendance> list) {
        if (list.isEmpty()) return;
        Set<Long> studentIds = list.stream().map(Attendance::getStudentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> lessonIds = list.stream().map(Attendance::getLessonId).collect(Collectors.toSet());

        // 历史考勤可能引用已软删学员，绕过 @TableLogic 取名
        Map<Long, String> studentNames = loadStudentNamesIncludeDeleted(studentIds);

        // 获取课次信息：绕过 @TableLogic（课次删后仍需显示日期+班级）
        List<ScheduleLesson> lessons;
        if (lessonIds.isEmpty()) {
            lessons = Collections.emptyList();
        } else {
            lessons = scheduleLessonMapper.selectByIdsIncludeDeleted(lessonIds);
        }
        Set<Long> classIds = lessons.stream().map(ScheduleLesson::getClassId).collect(Collectors.toSet());
        // 绕过 @TableLogic 取班级名（班级删后仍需显示）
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

        Map<Long, ScheduleLesson> lessonMap = lessons.stream()
                .collect(Collectors.toMap(ScheduleLesson::getId, sl -> sl, (a, b) -> a));

        for (Attendance a : list) {
            a.setStudentName(studentNames.getOrDefault(a.getStudentId(), ""));
            ScheduleLesson sl = lessonMap.get(a.getLessonId());
            if (sl != null) {
                String cn = classNames.getOrDefault(sl.getClassId(), "");
                a.setLessonInfo(cn + " " + sl.getLessonDate() + " " + sl.getStartTime());
            } else {
                a.setLessonInfo("");
            }
        }
    }

    /** 绕过 @TableLogic 加载学员姓名（包含已软删学员） */
    private Map<Long, String> loadStudentNamesIncludeDeleted(Set<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) return Collections.emptyMap();
        List<Map<String, Object>> raw = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
        return raw.stream()
                .collect(Collectors.toMap(
                        m -> ((Number) m.get("id")).longValue(),
                        m -> m.get("name") != null ? (String) m.get("name") : "",
                        (a, b) -> a));
    }

    @Override
    public Attendance getById(Long id) {
        return attendanceMapper.selectById(id);
    }

    /**
     * INC-89/73：把点名名单还原为「课次当日在班」并追加补课插班学员。
     *
     * <ol>
     *   <li>当日在班：按 class_student.join_time / leave_time 过滤，
     *       已离班但当天仍在班的学员保留（rosterTag=left，可正常补录考勤）；
     *       课次之后才加入的学员剔除；</li>
     *   <li>补课插班：该课次作为补课目标课次（makeup_lesson.status=1 已完成）的学员，
     *       本就不在本班名册，此前考勤记录已写入却在名单里看不到、无法核对或改判，
     *       这里追加展示（rosterTag=makeup）。</li>
     * </ol>
     *
     * <p>计算器/补课库不可用（单测手工构造）时原样返回当前在读名单。</p>
     */
    private List<ClassStudent> restoreRosterAtLessonDate(ScheduleLesson lesson, List<ClassStudent> currentRoster) {
        if (lesson == null || lesson.getLessonDate() == null || lesson.getClassId() == null) {
            return currentRoster;
        }
        LocalDate lessonDate = lesson.getLessonDate();
        List<ClassStudent> result = new ArrayList<>();

        if (attendanceRateCalculator != null) {
            // 重新取该班全部名册行（含已退出），按课次日期还原
            List<ClassStudent> allRows = classStudentMapper.selectList(
                    new LambdaQueryWrapper<ClassStudent>().eq(ClassStudent::getClassId, lesson.getClassId()));
            Set<Long> rosterAtDate = attendanceRateCalculator.rosterAt(allRows, lessonDate);
            Set<Long> currentIds = currentRoster.stream()
                    .map(ClassStudent::getStudentId).collect(Collectors.toSet());
            for (ClassStudent row : allRows) {
                if (row.getStudentId() == null || !rosterAtDate.contains(row.getStudentId())) {
                    continue;
                }
                if (!currentIds.contains(row.getStudentId())) {
                    row.setRosterTag("left"); // 当日在班、现已离班/转出
                    result.add(row);
                }
            }
            // 当前在读但课次当天尚未加入的（新转入补进历史名单）要剔除
            currentRoster.removeIf(cs -> cs.getStudentId() != null && !rosterAtDate.contains(cs.getStudentId()));
        }
        result.addAll(0, currentRoster);

        if (makeupLessonMapper != null) {
            List<com.pzhu.eduadmin.modules.student.entity.MakeupLesson> makeups =
                    makeupLessonMapper.selectList(new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                            .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getTargetScheduleId, lesson.getId())
                            .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 1));
            if (!makeups.isEmpty()) {
                Set<Long> existing = result.stream()
                        .map(ClassStudent::getStudentId).collect(Collectors.toSet());
                List<Long> makeupStudentIds = makeups.stream()
                        .map(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStudentId)
                        .filter(id -> id != null && !existing.contains(id))
                        .distinct().toList();
                if (!makeupStudentIds.isEmpty()) {
                    // 补课插班：只读展示用的临时行，不落 class_student，
                    // 提交考勤时由 submit 的补课放行分支（INC-73）允许写入。
                    Map<Long, String> mkNames = loadStudentNamesIncludeDeleted(new HashSet<>(makeupStudentIds));
                    for (Long sid : makeupStudentIds) {
                        ClassStudent mk = new ClassStudent();
                        mk.setClassId(lesson.getClassId());
                        mk.setStudentId(sid);
                        mk.setStatus(1);
                        mk.setStudentName(mkNames.getOrDefault(sid, ""));
                        mk.setRosterTag("makeup");
                        result.add(mk);
                    }
                }
            }
        }
        return result;
    }

    /** INC-73：该课次是否为该学员「已完成补课」的目标课次（补课插班放行，且不重复扣课时）。 */
    private boolean hasCompletedMakeup(Long studentId, Long lessonId) {
        if (makeupLessonMapper == null || studentId == null || lessonId == null) {
            return false;
        }
        return makeupLessonMapper.selectCount(
                new LambdaQueryWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                        .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStudentId, studentId)
                        .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getTargetScheduleId, lessonId)
                        .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 1)) > 0;
    }

    @Override
    public List<ClassStudent> getLessonStudents(Long lessonId) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null) throw new BusinessException(404, "课次不存在");
        List<ClassStudent> students = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, lesson.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        // INC-89/73：点名名单按课次日期还原「当日在班」，而不是当前在读名单——
        // 否则转班/退班学员在其原班历史课次里既看不到也无法补录考勤，
        // 而转入学员会出现在他还没进班的历史课次名单里。
        students = restoreRosterAtLessonDate(lesson, students);
        Set<Long> studentIds = students.stream().map(ClassStudent::getStudentId).collect(Collectors.toSet());
        Map<Long, String> names = loadStudentNamesIncludeDeleted(studentIds);
        students.forEach(student -> student.setStudentName(names.getOrDefault(student.getStudentId(), "")));
        if (studentIds.isEmpty()) {
            return students;
        }

        // 该课次所属课程：用于取"本课程"的剩余课时与到期日
        Long courseId = null;
        if (lesson.getClassId() != null) {
            ClassGroup classGroup = classGroupMapper.selectById(lesson.getClassId());
            if (classGroup != null) {
                courseId = classGroup.getCourseId();
            }
        }
        Map<Long, BigDecimal> remainingMap = new HashMap<>();
        Map<Long, LocalDate> expireMap = new HashMap<>();
        if (courseId != null) {
            List<LessonAccount> accounts = lessonAccountMapper.selectList(
                    new LambdaQueryWrapper<LessonAccount>()
                            .in(LessonAccount::getStudentId, studentIds)
                            .eq(LessonAccount::getCourseId, courseId));
            for (LessonAccount account : accounts) {
                remainingMap.merge(account.getStudentId(),
                        account.getRemainingLessons() == null ? BigDecimal.ZERO : account.getRemainingLessons(),
                        BigDecimal::add);
                if (account.getExpireDate() != null) {
                    expireMap.merge(account.getStudentId(), account.getExpireDate(),
                            (left, right) -> left.isBefore(right) ? left : right);
                }
            }
        }

        // 历史欠费：考勤中未核销的 arrear_lessons 合计（跨课程）
        Map<Long, BigDecimal> arrearMap = new HashMap<>();
        List<Attendance> arrears = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>()
                        .in(Attendance::getStudentId, studentIds)
                        .gt(Attendance::getArrearLessons, BigDecimal.ZERO));
        for (Attendance arrear : arrears) {
            arrearMap.merge(arrear.getStudentId(), arrear.getArrearLessons(), BigDecimal::add);
        }

        students.forEach(student -> {
            student.setRemainingLessons(remainingMap.getOrDefault(student.getStudentId(), BigDecimal.ZERO));
            student.setExpireDate(expireMap.get(student.getStudentId()));
            student.setArrears(arrearMap.getOrDefault(student.getStudentId(), BigDecimal.ZERO));
        });
        return students;
    }

    @Override
    public List<Attendance> getByLessonId(Long lessonId) {
        List<Attendance> list = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>().eq(Attendance::getLessonId, lessonId));
        if (!list.isEmpty()) {
            Set<Long> studentIds = list.stream().map(Attendance::getStudentId).collect(Collectors.toSet());
            List<Map<String, Object>> nameRows = studentMapper.selectNamesByIdsIncludeDeleted(studentIds);
            Map<Long, String> nameMap = new HashMap<>();
            for (Map<String, Object> row : nameRows) {
                Object id = row.get("id");
                Object name = row.get("name");
                if (id != null && name != null) nameMap.put(((Number) id).longValue(), String.valueOf(name));
            }
            for (Attendance a : list) a.setStudentName(nameMap.get(a.getStudentId()));
        }
        return list;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public void reverseDeductByLessonId(Long lessonId, Long operatorId) {
        List<Attendance> records = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>().eq(Attendance::getLessonId, lessonId));
        int reversed = 0;
        for (Attendance record : records) {
            // 仅回冲到课/迟到且实际扣减了的记录
            if ((record.getStatus() == 1 || record.getStatus() == 2)
                    && record.getDeductLessons() != null
                    && record.getDeductLessons().compareTo(BigDecimal.ZERO) > 0) {
                reverseDeduct(record, "调课/代课，原课次考勤作废");
                reversed++;
            }
            // 原课次调课/代课后整体作废：显式标记 status=5（已作废），统计口径自动排除；
            // 同时清空应扣/欠费，避免残留欠费计入应收账龄。
            if (record.getStatus() != null && record.getStatus() != 5) {
                record.setStatus(5);
                record.setDeductLessons(BigDecimal.ZERO);
                record.setRequiredLessons(BigDecimal.ZERO);
                record.setArrearLessons(BigDecimal.ZERO);
                if (record.getRemark() == null || record.getRemark().isBlank()) {
                    record.setRemark("调课/代课，原考勤作废");
                }
                attendanceMapper.updateById(record);
            }
        }
        log.info("调课审批回冲考勤扣减完成：lessonId={}, operatorId={}, 回冲记录数={}",
                lessonId, operatorId, reversed);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public Attendance submit(Attendance attendance) {
        // 校验考勤状态非空且为合法值，防止 NPE 和幽灵记录
        if (attendance.getStatus() == null || !java.util.Set.of(1, 2, 3, 4).contains(attendance.getStatus())) {
            throw new BusinessException(400, "无效的考勤状态（仅支持1=到课/2=迟到/3=请假/4=缺勤）");
        }

        // 校验客户端传入的扣减课时数，防止非法值（负数或过大）；0 表示不扣课时，合法
        if (attendance.getDeductLessons() != null
                && (attendance.getDeductLessons().compareTo(BigDecimal.ZERO) < 0
                    || attendance.getDeductLessons().compareTo(BigDecimal.TEN) > 0)) {
            throw new BusinessException(400, "扣减课时数无效");
        }

        // 1. 校验课次
        ScheduleLesson lesson = scheduleLessonMapper.selectById(attendance.getLessonId());
        if (lesson == null) throw new BusinessException(404, "课次不存在");
        if (!Integer.valueOf(1).equals(lesson.getStatus()) && !Integer.valueOf(2).equals(lesson.getStatus())) {
            throw new BusinessException(409, "该课次状态不允许考勤（非待上课/已完成）");
        }
        // 禁止对尚未开始的课次提交考勤：按课次开始时刻（lessonDate + startTime）判断，
        // 而非仅按日期——否则当天凌晨即可对当晚课次点名"已完成"。
        // lessonDate/startTime 可能为 null（部分历史课次/测试构造），必须判空，否则 NPE
        if (lesson.getLessonDate() != null) {
            if (lesson.getStartTime() != null) {
                if (java.time.LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime())
                        .isAfter(java.time.LocalDateTime.now())) {
                    throw new BusinessException(409, "课次尚未开始，不能提前考勤");
                }
            } else if (lesson.getLessonDate().isAfter(java.time.LocalDate.now())) {
                // 历史课次无开始时刻，退回按日期校验
                throw new BusinessException(409, "不能对未来课次提交考勤");
            }
        }

        // 1.1 教师角色校验课次归属（行级数据隔离）
        checkTeacherLessonOwnership(lesson);

        // INC-81：班级已停用时，其非历史课次不能再点名。
        // 停用入口现在会要求同时取消未来课次，但历史遗留数据（停用早于本次修复）里
        // 仍可能存在「班级 status=0 + 课次 status=1」的组合，放任点名会继续消耗课时并计入薪资。
        if (lesson.getClassId() != null && lesson.getLessonDate() != null
                && !lesson.getLessonDate().isBefore(LocalDate.now())) {
            ClassGroup lessonClass = classGroupMapper.selectById(lesson.getClassId());
            if (lessonClass != null && Integer.valueOf(0).equals(lessonClass.getStatus())) {
                throw new BusinessException(409, "该班级已停用，不能为停用班级当天及以后的课次考勤");
            }
        }

        // 1.2 校验学员是否在该班级报名（status=1 表示活跃报名）——A5 公共件统一口径
        // INC-73 例外：两类人不在「当前」名册但必须能被点名/改判——
        //   a) 已有该课次考勤记录的学员（补课插班由 MakeupServiceImpl 直接落库；
        //      课次当日在班、事后转班退班的学员同样有历史记录）；
        //   b) 该课次是 TA 已完成补课的目标课次。
        // 若继续按当前名册硬拦，点名页（已按当日名册 + 补课插班展示）改判会报
        // 「该学员未在此班级报名，无法考勤」，这些记录将永远无法修正。
        Attendance existing = attendanceMapper.selectOne(
                new LambdaQueryWrapper<Attendance>()
                        .eq(Attendance::getLessonId, attendance.getLessonId())
                        .eq(Attendance::getStudentId, attendance.getStudentId()));
        boolean makeupInsertion = existing == null && hasCompletedMakeup(attendance.getStudentId(), lesson.getId());
        // 已在库的补课到课考勤（备注以「补课到课」开头）：后续任何改判都必须继续免扣，
        // 不能因为本次提交覆盖了备注就在下一次改判时丢掉免扣标记、误扣正常课时
        boolean makeupAttendance = existing != null && existing.getRemark() != null
                && existing.getRemark().startsWith("补课到课");
        if (existing == null && !makeupInsertion) {
            com.pzhu.eduadmin.common.ClassMembership.assertInClass(classStudentMapper,
                    attendance.getStudentId(), lesson.getClassId(), "该学员未在此班级报名，无法考勤");
        }

        // 1.3 合同强约束：开启后未签署报名合同不允许记到课/上课
        if (contractGuard != null) {
            ClassGroup contractClass = classGroupMapper.selectById(lesson.getClassId());
            if (contractClass != null) {
                contractGuard.assertStudentSigned(attendance.getStudentId(), contractClass.getCourseId());
            }
        }

        // 2. 服务端强制扣减口径：到课(1)/迟到(2)按课次课节数（periodCount，80 分钟课=2 节）扣减，
        // 请假(3)/缺勤(4)不扣。不采信客户端提交的 deductLessons——两端历史提交值不一致
        // （管理端 1 / 教师端 0.5），且客户端可任意指定扣减值属审计风险；口径以服务端为准。
        // periodCount 缺失（历史课次/单测构造）按 1 节兜底，与 PeriodService.migrateExistingLessons
        // 的 ceil(时长/40) 口径一致；课消（lesson_flow 汇总）随实际扣减自动跟随，回冲按存量对称。
        // INC-73：补课插班学员的补课已在 makeup_lesson 流程结清（补课到课不扣课时），
        // 这里保持与 MakeupServiceImpl.recordMakeupAttendance 一致的零扣减，避免二次扣课。
        int deductPeriods = lesson.getPeriodCount() != null && lesson.getPeriodCount() > 0
                ? lesson.getPeriodCount() : 1;
        boolean noDeduction = makeupInsertion
                || (makeupAttendance && (attendance.getStatus() == 1 || attendance.getStatus() == 2));
        attendance.setDeductLessons(
                (attendance.getStatus() == 1 || attendance.getStatus() == 2) && !noDeduction
                        ? BigDecimal.valueOf(deductPeriods) : BigDecimal.ZERO);

        if (existing != null) {
            // 保护请假记录：存在已通过的请假审批（status=3, deductLessons=0）时，不允许覆盖为到课/迟到。
            // 但老师手工点名的请假（没有已通过请假单可撤销）不能一律锁死，否则该学员永远无法改判到课；
            // 只有确实挂着已通过请假单时才 409，引导先撤销请假审批。
            if (existing.getStatus() == 3 && BigDecimal.ZERO.compareTo(
                    existing.getDeductLessons() != null ? existing.getDeductLessons() : BigDecimal.ZERO) == 0
                    && (attendance.getStatus() == 1 || attendance.getStatus() == 2)
                    && (hasApprovedLeave(attendance.getStudentId(), lesson)
                            || isApprovedLeaveRemark(existing.getRemark()))) {
                throw new BusinessException(409, "该学员已通过请假审批，不可覆盖为到课/迟到；请先撤销请假审批");
            }
            // INC-33：已批准请假也不能被改成「缺勤」——缺勤会进到课率分母/欠费口径，
            // 等于绕过审批把合法请假变成旷课。必须先在请假管理里撤销审批再重记。
            if (existing.getStatus() == 3 && Integer.valueOf(4).equals(attendance.getStatus())
                    && (hasApprovedLeave(attendance.getStudentId(), lesson)
                            || isApprovedLeaveRemark(existing.getRemark()))) {
                throw new BusinessException(409, "该学员已通过请假审批，不可覆盖为缺勤；请先撤销请假审批");
            }
            Integer oldStatus = existing.getStatus();
            reverseDeduct(existing, "考勤改判为" + attendanceStatusLabel(attendance.getStatus()));
            // 直接更新现有记录
            existing.setStatus(attendance.getStatus());
            existing.setDeductLessons(attendance.getDeductLessons());
            if (attendance.getCheckTime() != null) existing.setCheckTime(attendance.getCheckTime());
            if (attendance.getRemark() != null) {
                // 补课到课考勤改判时保留原备注中的「补课到课」标记，避免下次再改判时被误扣正常课时
                existing.setRemark(makeupAttendance && !attendance.getRemark().startsWith("补课到课")
                        ? existing.getRemark() : attendance.getRemark());
            }
            attendanceMapper.updateById(existing);
            attendance.setId(existing.getId());
            // 考勤改判可能影响已确认/已发放的教师薪资月份 → 提示财务待复核
            if (!Objects.equals(oldStatus, attendance.getStatus())) {
                notifySalaryReview(lesson, existing.getId(), oldStatus,
                        attendance.getStatus(), attendance.getStudentId());
            }
        } else {
            // 3. 保存考勤
            Integer oldStatusForNotify = null;
            if (attendance.getCheckTime() == null) attendance.setCheckTime(LocalDateTime.now());
            // 捕获唯一键冲突（并发提交），转为更新路径
            try {
                attendanceMapper.insert(attendance);
                // INC-82：向「已结课且所属月份薪资已确认/已发放」的课次补录考勤，同样会改写教师课次统计，
                // 与改判旧记录的影响一致，必须同样生成薪资待复核待办（此前只有改判会提示）。
                if (Integer.valueOf(2).equals(lesson.getStatus())) {
                    notifySalaryReview(lesson, attendance.getId(), null,
                            attendance.getStatus(), attendance.getStudentId());
                }
            } catch (org.springframework.dao.DuplicateKeyException e) {
                Attendance conflicted = attendanceMapper.selectOne(
                        new LambdaQueryWrapper<Attendance>()
                                .eq(Attendance::getLessonId, attendance.getLessonId())
                                .eq(Attendance::getStudentId, attendance.getStudentId()));
                if (conflicted == null) {
                    // 冲突来自主键（客户端传入了已存在的id），不能吞掉异常继续扣课时
                    throw new BusinessException(409, "考勤记录冲突，请重试");
                }
                // 并发分支同样需要请假保护——若并发请假审批已写入请假考勤(status=3, deduct=0)，
            // 不可覆盖为到课/迟到，否则已批准请假被静默取消且会扣课时（绕过业务规则）；
            // 同样仅限确有已通过请假单，老师手工点的请假允许改判
            if (Integer.valueOf(3).equals(conflicted.getStatus())
                    && BigDecimal.ZERO.compareTo(conflicted.getDeductLessons() != null ? conflicted.getDeductLessons() : BigDecimal.ZERO) == 0
                    && (attendance.getStatus() == 1 || attendance.getStatus() == 2)
                    && (hasApprovedLeave(attendance.getStudentId(), lesson)
                            || isApprovedLeaveRemark(conflicted.getRemark()))) {
                throw new BusinessException(409, "该学员已通过请假审批，不可覆盖为到课/迟到；请先撤销请假审批");
            }
                // INC-33：并发分支同样禁止把已批请假改成缺勤
                if (Integer.valueOf(3).equals(conflicted.getStatus())
                        && Integer.valueOf(4).equals(attendance.getStatus())
                        && (hasApprovedLeave(attendance.getStudentId(), lesson)
                            || isApprovedLeaveRemark(conflicted.getRemark()))) {
                    throw new BusinessException(409, "该学员已通过请假审批，不可覆盖为缺勤；请先撤销请假审批");
                }
                reverseDeduct(conflicted, "考勤改判为" + attendanceStatusLabel(attendance.getStatus()));
                oldStatusForNotify = conflicted.getStatus();
                boolean conflictedMakeup = conflicted.getRemark() != null
                        && conflicted.getRemark().startsWith("补课到课");
                if (conflictedMakeup && (attendance.getStatus() == 1 || attendance.getStatus() == 2)) {
                    // 并发撞到的是补课到课考勤：继续保持免扣，避免覆盖备注后误扣正常课时
                    attendance.setDeductLessons(BigDecimal.ZERO);
                }
                conflicted.setStatus(attendance.getStatus());
                conflicted.setDeductLessons(attendance.getDeductLessons());
                if (attendance.getCheckTime() != null) conflicted.setCheckTime(attendance.getCheckTime());
                if (attendance.getRemark() != null) {
                    conflicted.setRemark(conflictedMakeup && !attendance.getRemark().startsWith("补课到课")
                            ? conflicted.getRemark() : attendance.getRemark());
                }
                attendanceMapper.updateById(conflicted);
                attendance.setId(conflicted.getId());
                // INC-82：并发转为更新的分支同样要给出薪资复核提示，口径与正常改判一致
                if (!Objects.equals(oldStatusForNotify, attendance.getStatus())) {
                    notifySalaryReview(lesson, conflicted.getId(), oldStatusForNotify,
                            attendance.getStatus(), attendance.getStudentId());
                }
            }
        }

        // 4. 计算课时扣减（到课/迟到均扣）
        if (attendance.getStatus() == 1 || attendance.getStatus() == 2) {
            deductLessons(attendance, lesson);
        } else {
            // 请假/缺勤不扣课时：清空应扣/欠费口径，避免历史欠费残留
            attendance.setRequiredLessons(BigDecimal.ZERO);
            attendance.setArrearLessons(BigDecimal.ZERO);
            updateLessonAccountingFields(attendance);
        }

        // 5. 考勤全部提交后自动结课（P0）
        tryAutoCompleteLesson(lesson);

        // 5.1 已结课课次：重新评估考勤是否补齐（补齐后清除「待补录」标记，不重复提醒）
        if (lessonCompletionService != null && Integer.valueOf(2).equals(lesson.getStatus())) {
            try {
                lessonCompletionService.evaluateAttendancePending(lesson, false);
            } catch (Exception e) {
                log.warn("考勤待补录状态刷新失败, lessonId={}", lesson.getId(), e);
            }
        }

        // 操作日志（日志失败不应回滚考勤事务）
        try {
            operationLogService.log("考勤管理", "提交考勤（学员=" + nameResolver.getStudentName(attendance.getStudentId())
                    + "，课次id=" + attendance.getLessonId() + "，状态=" + attendance.getStatus() + "）");
        } catch (Exception e) {
            log.warn("考勤操作日志写入失败", e);
        }

        return attendance;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public List<Attendance> batchSubmit(Long lessonId, List<Attendance> list) {
        List<Attendance> results = new java.util.ArrayList<>(list.size());
        for (Attendance a : list) {
            a.setLessonId(lessonId);
            results.add(submit(a));
        }
        populateAttendanceNames(results);
        return results;
    }

    @Override
    public Page<Attendance> pageByStudentId(Long studentId, int pageNum, int pageSize) {
        Page<Attendance> page = attendanceMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<Attendance>().eq(Attendance::getStudentId, studentId)
                        .orderByDesc(Attendance::getCheckTime));
        populateAttendanceNames(page.getRecords());
        return page;
    }

    @Override
    public List<ScheduleLesson> getStudentSchedules(Long studentId) {
        // 1. 查询学员所在的班级
        List<ClassStudent> enrollments = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getStudentId, studentId)
                        .eq(ClassStudent::getStatus, 1));
        if (enrollments.isEmpty()) return List.of();

        List<Long> classIds = enrollments.stream().map(ClassStudent::getClassId).toList();

        // 2. 一次性查所有班级（含 courseId → 用于回查课程名）
        List<ClassGroup> classes = classGroupMapper.selectBatchIds(classIds);
        Map<Long, ClassGroup> classMap = classes.stream()
                .collect(Collectors.toMap(ClassGroup::getId, c -> c));

        // 3. 一次性查课程名（绕过 @TableLogic 防止已软删课程拿不到）
        Set<Long> courseIds = classes.stream().map(ClassGroup::getCourseId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> courseNameMap = courseIds.isEmpty() ? Collections.emptyMap()
                : courseMapper.selectNamesByIdsIncludeDeleted(courseIds).stream()
                .collect(Collectors.toMap(m -> ((Number) m.get("id")).longValue(), m -> (String) m.get("name"), (a, b) -> a));

        // 4. 一次性查教师姓名
        Set<Long> teacherIds = new java.util.HashSet<>();
        for (ClassGroup c : classes) if (c.getTeacherId() != null) teacherIds.add(c.getTeacherId());
        Map<Long, String> teacherNameMap = teacherIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(teacherIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getRealName() != null && !u.getRealName().isBlank() ? u.getRealName() : u.getUsername()));

        // 5. 一次性查教室名
        Set<Long> classroomIds = new java.util.HashSet<>();
        // 暂时教室名留待第 6 步从 schedule_lesson 收集
        // 6. 查询课次
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .in(ScheduleLesson::getClassId, classIds)
                        .in(ScheduleLesson::getStatus, 1, 2)
                        .orderByAsc(ScheduleLesson::getLessonDate)
                        .orderByAsc(ScheduleLesson::getStartTime));
        if (lessons.isEmpty()) return List.of();

        for (ScheduleLesson l : lessons) {
            if (l.getClassroomId() != null) classroomIds.add(l.getClassroomId());
        }
        Map<Long, String> classroomNameMap = classroomIds.isEmpty() ? Collections.emptyMap()
                : classroomMapper.selectBatchIds(classroomIds).stream()
                .collect(Collectors.toMap(Classroom::getId, Classroom::getName));

        // 6.5 查询该学员的请假记录（按日期匹配，排除已拒绝），用于课表显示"请假中/已请假"
        List<LeaveRequest> leaves = leaveRequestMapper.selectList(
                new LambdaQueryWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getStudentId, studentId)
                        .ne(LeaveRequest::getStatus, 3)
                        .ge(LeaveRequest::getLessonDate, LocalDate.now().minusDays(7)));
        // 使用复合键（scheduleId + lessonDate）构建请假映射，
        // 避免同一日期不同班级/课次的请假相互影响。
        // 已关联具体课次的请假用 "scheduleId_date" 精确匹配；
        // 未关联课次的请假（待审核）用 "null_date" 作为日期级别兜底。
        Map<String, Integer> leaveStatusMap = new java.util.HashMap<>();
        for (LeaveRequest leave : leaves) {
            String key = (leave.getScheduleId() != null
                    ? leave.getScheduleId().toString() : "null") + "_" + leave.getLessonDate();
            leaveStatusMap.putIfAbsent(key, leave.getStatus());
        }

        // 7. 填充关联名称 + 请假状态
        for (ScheduleLesson l : lessons) {
            ClassGroup cg = classMap.get(l.getClassId());
            if (cg != null) {
                l.setClassName(cg.getClassName());
                l.setTeacherName(teacherNameMap.getOrDefault(cg.getTeacherId(), "未指定"));
                // 课程名 + 课程ID（前端按 courseId 分组显示）
                l.setCourseName(courseNameMap.getOrDefault(cg.getCourseId(), ""));
                l.setCourseId(cg.getCourseId());
            }
            l.setClassroomName(classroomNameMap.getOrDefault(l.getClassroomId(), ""));
            // 先按课次ID精确匹配请假状态，再回退到日期级别（兼容未关联课次的待审核请假）
            Integer leaveStatus = leaveStatusMap.get(l.getId() + "_" + l.getLessonDate());
            if (leaveStatus == null) {
                leaveStatus = leaveStatusMap.get("null_" + l.getLessonDate());
            }
            l.setLeaveStatus(leaveStatus);
        }
        return lessons;
    }

    @Override
    public Page<ScheduleLesson> pageTeacherLessons(Long teacherId, int pageNum, int pageSize, String dateFrom, String dateTo) {
        LambdaQueryWrapper<ScheduleLesson> wrapper = new LambdaQueryWrapper<ScheduleLesson>()
                .eq(ScheduleLesson::getTeacherId, teacherId)
                .in(ScheduleLesson::getStatus, 1, 2);
        if (dateFrom != null && !dateFrom.isBlank()) {
            try {
                wrapper.ge(ScheduleLesson::getLessonDate, java.time.LocalDate.parse(dateFrom.trim()));
            } catch (java.time.format.DateTimeParseException e) {
                throw new com.pzhu.eduadmin.common.BusinessException(400, "开始日期格式不正确，应为 yyyy-MM-dd");
            }
        }
        if (dateTo != null && !dateTo.isBlank()) {
            try {
                wrapper.le(ScheduleLesson::getLessonDate, java.time.LocalDate.parse(dateTo.trim()));
            } catch (java.time.format.DateTimeParseException e) {
                throw new com.pzhu.eduadmin.common.BusinessException(400, "结束日期格式不正确，应为 yyyy-MM-dd");
            }
        }
        wrapper.orderByDesc(ScheduleLesson::getLessonDate);
        Page<ScheduleLesson> page = scheduleLessonMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        if (!page.getRecords().isEmpty()) populateLessonDisplayNames(page.getRecords());
        return page;
    }

    private void populateLessonDisplayNames(List<ScheduleLesson> list) {
        Set<Long> classIds = list.stream().map(ScheduleLesson::getClassId).collect(Collectors.toSet());
        Map<Long, ClassGroup> classMap = classGroupMapper.selectBatchIds(classIds).stream()
                .collect(Collectors.toMap(ClassGroup::getId, c -> c, (a, b) -> a));
        Set<Long> courseIds = classMap.values().stream().map(ClassGroup::getCourseId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> courseNameMap = new HashMap<>();
        if (!courseIds.isEmpty()) {
            List<Course> courses = courseMapper.selectBatchIds(courseIds);
            for (Course c : courses) courseNameMap.put(c.getId(), c.getName());
        }
        Set<Long> classroomIds = list.stream().map(ScheduleLesson::getClassroomId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> classroomNameMap = classroomIds.isEmpty() ? Collections.emptyMap()
                : classroomMapper.selectBatchIds(classroomIds).stream()
                    .collect(Collectors.toMap(Classroom::getId, Classroom::getName, (a, b) -> a));
        for (ScheduleLesson s : list) {
            ClassGroup cg = classMap.get(s.getClassId());
            if (cg != null) {
                s.setClassName(cg.getClassName());
                s.setCourseId(cg.getCourseId());
                s.setCourseName(courseNameMap.getOrDefault(cg.getCourseId(), ""));
            }
            s.setClassroomName(classroomNameMap.getOrDefault(s.getClassroomId(), ""));
        }
    }

    @Override
    public List<Map<String, Object>> listStudentAttendanceTrend(Long studentId, int months) {
        int monthCount = Math.max(1, Math.min(months, 24));
        YearMonth endMonth = YearMonth.now();
        YearMonth startMonth = endMonth.minusMonths(monthCount - 1L);
        LocalDate from = startMonth.atDay(1);
        LocalDate to = endMonth.atEndOfMonth();

        // 预填月份，保证无考勤的月份也返回 0（前端折线图不中断）
        Map<YearMonth, int[]> buckets = new java.util.LinkedHashMap<>();
        for (int i = 0; i < monthCount; i++) {
            buckets.put(startMonth.plusMonths(i), new int[2]);
        }

        List<Attendance> records = attendanceMapper.selectList(new LambdaQueryWrapper<Attendance>()
                .eq(Attendance::getStudentId, studentId)
                .ge(Attendance::getCheckTime, from.atStartOfDay())
                .lt(Attendance::getCheckTime, to.plusDays(1).atStartOfDay()));
        if (!records.isEmpty()) {
            Set<Long> lessonIds = records.stream().map(Attendance::getLessonId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, ScheduleLesson> lessons = lessonIds.isEmpty() ? Collections.emptyMap()
                    : scheduleLessonMapper.selectByIdsIncludeDeleted(lessonIds).stream()
                            .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
            for (Attendance attendance : records) {
                // status=5 为调课/代课后的已作废记录，不纳入出勤统计
                if (Integer.valueOf(5).equals(attendance.getStatus())) {
                    continue;
                }
                ScheduleLesson lesson = lessons.get(attendance.getLessonId());
                LocalDate lessonDate = lesson != null && lesson.getLessonDate() != null
                        ? lesson.getLessonDate()
                        : (attendance.getCheckTime() != null ? attendance.getCheckTime().toLocalDate() : null);
                if (lessonDate == null || lessonDate.isBefore(from) || lessonDate.isAfter(to)) {
                    continue;
                }
                int[] bucket = buckets.get(YearMonth.from(lessonDate));
                if (bucket == null) {
                    continue;
                }
                bucket[0]++;
                if (Integer.valueOf(1).equals(attendance.getStatus())
                        || Integer.valueOf(2).equals(attendance.getStatus())) {
                    bucket[1]++;
                }
            }
        }

        List<Map<String, Object>> result = new java.util.ArrayList<>(monthCount);
        for (Map.Entry<YearMonth, int[]> entry : buckets.entrySet()) {
            int total = entry.getValue()[0];
            int present = entry.getValue()[1];
            // 保留两位小数：8/10 → 0.8，1/3 → 0.33
            double rate = total == 0 ? 0.0 : Math.round(present * 100.0 / total) / 100.0;
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("month", entry.getKey().toString());
            row.put("total", total);
            row.put("present", present);
            row.put("rate", rate);
            result.add(row);
        }
        return result;
    }

    @Override
    public List<ScheduleLesson> getTodayLessons(Long teacherId) {
        LocalDate today = LocalDate.now();
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                new LambdaQueryWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getTeacherId, teacherId)
                        .eq(ScheduleLesson::getLessonDate, today)
                        .in(ScheduleLesson::getStatus, 1, 2)
                        .orderByAsc(ScheduleLesson::getStartTime));
        for (ScheduleLesson l : lessons) {
            l.setClassName(getClassNameSafe(l.getClassId()));
            // 标记是否已迟（当前时间>开始时间 且 状态仍为待上课）
            // 使用99代替2，避免与请假状态语义冲突（2=请假已通过）
            if (l.getStatus() == 1 && l.getStartTime() != null) {
                l.setLeaveStatus(LocalTime.now().isAfter(l.getStartTime()) ? 99 : null);
            }
        }
        return lessons;
    }

    private String getClassNameSafe(Long classId) {
        if (classId == null) return "";
        ClassGroup cg = classGroupMapper.selectById(classId);
        return cg != null ? cg.getClassName() : "";
    }

    @Override
    public void checkTeacherLessonOwnership(Long lessonId) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在");
        }
        checkTeacherLessonOwnership(lesson);
    }

    // ===== 私有方法 =====

    /**
     * 该学员在该课次上是否存在「已通过」的请假（INC-33）。
     * 优先按 scheduleId 精确匹配，历史无 scheduleId 的请假退回按日期匹配。
     */
    /** 请假审批生成的考勤备注以「请假审批…」开头。 */
    private boolean isApprovedLeaveRemark(String remark) {
        return remark != null && remark.startsWith("请假审批");
    }

    private boolean hasApprovedLeave(Long studentId, ScheduleLesson lesson) {
        if (studentId == null || lesson == null) {
            return false;
        }
        Long count = leaveRequestMapper.selectCount(new LambdaQueryWrapper<LeaveRequest>()
                .eq(LeaveRequest::getStudentId, studentId)
                .eq(LeaveRequest::getStatus, 2)
                .and(w -> {
                    w.eq(LeaveRequest::getScheduleId, lesson.getId());
                    if (lesson.getLessonDate() != null) {
                        w.or(o -> o.isNull(LeaveRequest::getScheduleId)
                                .eq(LeaveRequest::getLessonDate, lesson.getLessonDate()));
                    }
                }));
        return count != null && count > 0;
    }

    /** 校验教师角色：当前课次是否属于当前登录教师 */
    private void checkTeacherLessonOwnership(ScheduleLesson lesson) {
        com.pzhu.eduadmin.security.LoginUser loginUser = CurrentUserHolder.get();
        if (loginUser == null) {
            throw new BusinessException(401, "未获取到用户上下文，请重新登录");
        }
        if ("TEACHER".equals(loginUser.getRoleCode())) {
            if (!loginUser.getUserId().equals(lesson.getTeacherId())) {
                throw new BusinessException(403, "该课次不属于您，无法操作");
            }
        }
    }

    /** 回冲旧考勤扣减（到课/迟到扣减均需回冲）*/
    private void reverseDeduct(Attendance old) {
        reverseDeduct(old, "考勤变更");
    }

    /**
     * INC-104：回冲需要家长可见。此前只有「扣课时」方向发通知，
     * 改判缺勤/删除考勤/调课作废导致的课时返还完全静默，家长端余额与实际相反。
     */
    private void reverseDeduct(Attendance old, String reasonText) {
        // 跳过 null 和 <=0 的 deductLessons，防止负数导致回冲时窃取课时
        if ((old.getStatus() != 1 && old.getStatus() != 2)
                || old.getDeductLessons() == null
                || old.getDeductLessons().compareTo(BigDecimal.ZERO) <= 0) return;
        // 找到课时账户并回冲（课次可能已软删，绕过 @TableLogic）
        List<ScheduleLesson> lessons = scheduleLessonMapper.selectByIdsIncludeDeleted(Collections.singleton(old.getLessonId()));
        if (lessons.isEmpty()) {
            log.warn("[attendance] 回冲跳过：课次不存在或已删除, attendanceId={}, lessonId={}",
                    old.getId(), old.getLessonId());
            return;
        }
        ScheduleLesson lesson = lessons.get(0);
        // 班级也可能已软删，绕过 @TableLogic 查 courseId
        Long courseId = classGroupMapper.selectCourseIdByIdIncludeDeleted(lesson.getClassId());
        if (courseId == null) {
            log.warn("[attendance] 回冲跳过：班级/课程不存在, attendanceId={}, classId={}",
                    old.getId(), lesson.getClassId());
            return;
        }
        LessonAccount account = lessonAccountMapper.selectOne(
                new LambdaQueryWrapper<LessonAccount>()
                        .eq(LessonAccount::getStudentId, old.getStudentId())
                        .eq(LessonAccount::getCourseId, courseId));
        if (account == null) {
            log.warn("[attendance] 回冲跳过：课时账户不存在, attendanceId={}, studentId={}, courseId={}",
                    old.getId(), old.getStudentId(), courseId);
            return;
        }

        BigDecimal beforeBalance = account.getRemainingLessons();
        BigDecimal afterBalance = beforeBalance.add(old.getDeductLessons());
        // CAS 中纳入 version 校验并递增，防止与财务模块 updateById 并发时丢失更新
        int rows = lessonAccountMapper.update(null,
                new LambdaUpdateWrapper<LessonAccount>()
                        .eq(LessonAccount::getId, account.getId())
                        .eq(LessonAccount::getRemainingLessons, beforeBalance)
                        .eq(LessonAccount::getVersion, account.getVersion())
                        .set(LessonAccount::getRemainingLessons, afterBalance)
                        .set(LessonAccount::getVersion, account.getVersion() + 1));
        if (rows == 0) throw new BusinessException(409, "课时账户更新冲突，请重试");

        LessonFlow flow = new LessonFlow();
        flow.setAccountId(account.getId());
        flow.setStudentId(old.getStudentId());
        flow.setLessonId(old.getLessonId());
        flow.setSourceType(3); // 回冲
        flow.setSourceId(old.getId());
        flow.setChangeAmount(old.getDeductLessons());
        flow.setChangeType(1); // 增加（回冲=归还）
        flow.setBeforeBalance(beforeBalance);
        flow.setAfterBalance(afterBalance);
        flow.setRemark("删除考勤回冲");
        lessonFlowMapper.insert(flow);

        // INC-104：课时返还通知家长（事务提交后发送，失败不影响回冲本身）
        if (parentNotifyService != null) {
            final Long studentId = old.getStudentId();
            final Long lessonId = old.getLessonId();
            final Long attendanceId = old.getId();
            final BigDecimal refunded = old.getDeductLessons();
            final String reason = reasonText;
            com.pzhu.eduadmin.common.AfterCommitNotifier.run(() -> {
                try {
                    parentNotifyService.notifyAttendanceRefunded(studentId, lessonId, attendanceId, refunded, reason);
                } catch (Exception e) {
                    log.warn("课时返还通知发送失败, studentId={}, lessonId={}", studentId, lessonId, e);
                }
            });
        }
    }

    /** 扣减课时 */
    private void deductLessons(Attendance attendance, ScheduleLesson lesson) {
        BigDecimal deduct = attendance.getDeductLessons();
        if (deduct == null || BigDecimal.ZERO.compareTo(deduct) >= 0) return;

        // 停课学员保护（V18）：停课期间不消耗课时，禁止提交到课/迟到等扣课时考勤。
        // 请假(3)/缺勤(4)不扣课时不在此拦截范围；管理员应先为学员办理复课再记到课考勤。
        com.pzhu.eduadmin.modules.student.entity.Student suspendCheck =
                studentMapper.selectById(attendance.getStudentId());
        if (suspendCheck != null && suspendCheck.getStatus() != null && suspendCheck.getStatus() == 2) {
            throw new BusinessException(409, "该学员已停课，停课期间不允许记到课/迟到扣课时；请先办理复课");
        }

        LessonAccount account = findAccount(attendance.getStudentId(), lesson.getClassId());
        if (account == null) throw new BusinessException(409, "该学员无课时账户，请先充值");

        // 课时账户过期保护：过期后不再自动扣课，需续费/复课延期后再扣。
        // 回冲（reverseDeduct）不经过本方法，因此历史冲销与请假回退不受影响。
        if (account.getExpireDate() != null && account.getExpireDate().isBefore(LocalDate.now())) {
            throw new BusinessException(409,
                    "课时账户已于 " + account.getExpireDate() + " 过期，无法扣课，请先续费或办理复课延期");
        }

        BigDecimal before = account.getRemainingLessons() == null ? BigDecimal.ZERO : account.getRemainingLessons();
        BigDecimal actualDeduct = before.compareTo(deduct) >= 0 ? deduct : before;
        BigDecimal arrear = deduct.subtract(actualDeduct);
        BigDecimal after = before.subtract(actualDeduct);

        attendance.setRequiredLessons(deduct);
        attendance.setArrearLessons(arrear);
        // 将实际扣减数/欠费回写考勤记录，防止回冲时按请求数多退课时
        attendance.setDeductLessons(actualDeduct);
        updateLessonAccountingFields(attendance);

        if (actualDeduct.compareTo(BigDecimal.ZERO) > 0) {
            // CAS 中纳入 version 校验并递增，防止与财务模块 updateById 并发时丢失更新
            int rows = lessonAccountMapper.update(null,
                    new LambdaUpdateWrapper<LessonAccount>()
                            .eq(LessonAccount::getId, account.getId())
                            .eq(LessonAccount::getRemainingLessons, before)
                            .eq(LessonAccount::getVersion, account.getVersion())
                            .set(LessonAccount::getRemainingLessons, after)
                            .set(LessonAccount::getVersion, account.getVersion() + 1));
            if (rows == 0) throw new BusinessException(409, "课时账户更新冲突，请重试");

            // 写流水（欠费只记录应扣/实扣/欠费，不产生虚假的余额变动）
            LessonFlow flow = new LessonFlow();
            flow.setAccountId(account.getId());
            flow.setStudentId(attendance.getStudentId());
            flow.setLessonId(attendance.getLessonId());
            flow.setSourceType(2); // 考勤消费
            flow.setSourceId(attendance.getId());
            flow.setChangeAmount(actualDeduct.negate());
            flow.setChangeType(2); // 减少
            flow.setBeforeBalance(before);
            flow.setAfterBalance(after);
            flow.setRemark(arrear.compareTo(BigDecimal.ZERO) > 0 ? "课时不足，扣至0并记欠费" : "正常考勤扣课时");
            lessonFlowMapper.insert(flow);
        }

        // 余额 ≤ 阈值（含 0）立即提醒续费
        if (reminderService != null) {
            BigDecimal threshold = reminderService.getLowBalanceThreshold();
            if (after.compareTo(threshold) <= 0) {
                runAfterCommit(() -> reminderService.notifyLowBalance(account, after));
            }
        }
        // 课时不足：落欠费 + 生成续费任务/家长通知
        if (arrear.compareTo(BigDecimal.ZERO) > 0 && reminderService != null) {
            BigDecimal finalArrear = arrear;
            BigDecimal finalActual = actualDeduct;
            runAfterCommit(() -> reminderService.notifyLessonArrear(
                    attendance.getStudentId(), lesson.getClassId(), deduct, finalActual, finalArrear, attendance.getId()));
        }
    }

    /** 回写考勤的应扣/实扣/欠费字段。 */
    private void updateLessonAccountingFields(Attendance attendance) {
        if (attendance.getId() == null) return;
        attendanceMapper.update(null,
                new LambdaUpdateWrapper<Attendance>()
                        .eq(Attendance::getId, attendance.getId())
                        .set(Attendance::getDeductLessons,
                                attendance.getDeductLessons() == null ? BigDecimal.ZERO : attendance.getDeductLessons())
                        .set(Attendance::getRequiredLessons,
                                attendance.getRequiredLessons() == null ? BigDecimal.ZERO : attendance.getRequiredLessons())
                        .set(Attendance::getArrearLessons,
                                attendance.getArrearLessons() == null ? BigDecimal.ZERO : attendance.getArrearLessons()));
    }

    /**
     * 考勤全部提交后自动结课：班级当前活跃学员均已产生考勤记录时，课次状态 1 → 2。
     * 该规则只提升状态，不会把已完成课次改回待上课。
     */
    private void tryAutoCompleteLesson(ScheduleLesson lesson) {
        if (lesson == null || !Integer.valueOf(1).equals(lesson.getStatus())) return;
        List<ClassStudent> activeStudents = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, lesson.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        if (activeStudents.isEmpty()) return;
        Set<Long> activeIds = activeStudents.stream()
                .map(ClassStudent::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (activeIds.isEmpty()) return;
        List<Attendance> records = attendanceMapper.selectList(
                new LambdaQueryWrapper<Attendance>()
                        .eq(Attendance::getLessonId, lesson.getId())
                        .in(Attendance::getStudentId, activeIds));
        Set<Long> checkedIds = records.stream()
                .map(Attendance::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!checkedIds.containsAll(activeIds)) return;
        int rows = scheduleLessonMapper.update(null,
                new LambdaUpdateWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getId, lesson.getId())
                        .eq(ScheduleLesson::getStatus, 1)
                        .set(ScheduleLesson::getStatus, 2));
        if (rows > 0) {
            lesson.setStatus(2);
            log.info("考勤全部提交，课次自动结课：lessonId={}", lesson.getId());
        }
    }

    @Override
    public void notifySalaryReviewOnAttendanceChange(ScheduleLesson lesson, Long attendanceId,
                                                     Integer oldStatus, Integer newStatus, Long studentId) {
        notifySalaryReview(lesson, attendanceId, oldStatus, newStatus, studentId);
    }

    /**
     * 考勤改判影响已确认(2)/已发放(3)薪资月份时，向财务/超管生成「薪资待复核」待办。
     * 仅在状态真正变化时触发，通知在事务提交后发送。
     */
    private void notifySalaryReview(ScheduleLesson lesson, Long attendanceId, Integer oldStatus,
                                    Integer newStatus, Long studentId) {
        if (teacherSalaryMapper == null || notificationService == null || lesson == null
                || lesson.getTeacherId() == null || lesson.getLessonDate() == null) {
            return;
        }
        String month = YearMonth.from(lesson.getLessonDate()).toString();
        List<TeacherSalary> salaries = teacherSalaryMapper.selectList(
                new LambdaQueryWrapper<TeacherSalary>()
                        .eq(TeacherSalary::getTeacherId, lesson.getTeacherId())
                        .eq(TeacherSalary::getSalaryMonth, month)
                        .in(TeacherSalary::getStatus, 2, 3));
        if (salaries.isEmpty()) return;
        TeacherSalary salary = salaries.get(0);
        String studentName = nameResolver.getStudentName(studentId);
        String content = "课次 " + lesson.getLessonDate() + " 的考勤已改判（学员 " + studentName
                + "：" + attendanceStatusLabel(oldStatus) + " → " + attendanceStatusLabel(newStatus)
                + "）。该教师 " + month + " 薪资已确认/已发放，请复核课次统计与薪资。";
        final String dedupe = "SALARY_REVIEW:" + salary.getId() + ":" + attendanceId + ":" + newStatus;
        List<User> receivers = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getStatus, 1)
                .in(User::getRoleCode, "SUPER_ADMIN", "FINANCE", "EDU_ADMIN"));
        runAfterCommit(() -> {
            for (User receiver : receivers) {
                Notification notification = new Notification();
                notification.setUserId(receiver.getId());
                notification.setType("SALARY_REVIEW");
                notification.setTitle("教师薪资待复核");
                notification.setContent(content);
                notification.setRelatedId(lesson.getId());
                notificationService.sendOnce(receiver.getId(), notification,
                        dedupe + ":" + receiver.getId());
            }
        });
    }

    private String attendanceStatusLabel(Integer status) {
        if (status == null) return "未考勤";
        return switch (status) {
            case 1 -> "到课";
            case 2 -> "迟到";
            case 3 -> "请假";
            case 4 -> "缺勤";
            case 5 -> "已作废";
            default -> String.valueOf(status);
        };
    }

    /** 事务提交后执行提醒，避免通知先于数据提交产生幽灵消息。 */
    private void runAfterCommit(Runnable action) {        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        action.run();
                    } catch (Exception e) {
                        log.warn("考勤扣课后的提醒发送失败", e);
                    }
                }
            });
        } else {
            try {
                action.run();
            } catch (Exception e) {
                log.warn("考勤扣课后的提醒发送失败", e);
            }
        }
    }

    /** 根据 studentId 和 classId 查找课时账户 */
    private LessonAccount findAccount(Long studentId, Long classId) {
        ClassGroup cg = classGroupMapper.selectById(classId);
        if (cg == null) return null;
        return lessonAccountMapper.selectOne(
                new LambdaQueryWrapper<LessonAccount>()
                        .eq(LessonAccount::getStudentId, studentId)
                        .eq(LessonAccount::getCourseId, cg.getCourseId()));
    }
}
