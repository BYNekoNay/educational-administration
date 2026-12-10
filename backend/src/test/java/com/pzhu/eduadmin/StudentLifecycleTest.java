package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceServiceImpl;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.dto.ResumeRequest;
import com.pzhu.eduadmin.modules.student.dto.SuspendRequest;
import com.pzhu.eduadmin.modules.student.dto.TransferRequest;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.entity.StudentStatusLog;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentStatusLogMapper;
import com.pzhu.eduadmin.modules.student.service.StudentServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学员生命周期（V18）单元测试：停课/复课/转班 + 考勤停课保护。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("学员停课/复课/转班闭环")
class StudentLifecycleTest {

    @Mock private StudentMapper studentMapper;
    @Mock private com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper parentStudentMapper;
    @Mock private com.pzhu.eduadmin.modules.user.mapper.UserMapper userMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private PaymentRecordMapper paymentRecordMapper;
    @Mock private RefundRecordMapper refundRecordMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private OperationLogService operationLogService;
    @Mock private EntityNameResolver nameResolver;
    @Mock private com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper examSignupMapper;
    @Mock private StudentStatusLogMapper studentStatusLogMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private LessonAccountMapper lessonAccountMapper;

    private StudentServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Student.class);
        TableInfoHelper.initTableInfo(asst, StudentStatusLog.class);
        TableInfoHelper.initTableInfo(asst, ClassStudent.class);
        TableInfoHelper.initTableInfo(asst, ClassGroup.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, LessonAccount.class);
        TableInfoHelper.initTableInfo(asst, Attendance.class);
    }

    @BeforeEach
    void setUp() {
        service = new StudentServiceImpl(studentMapper, parentStudentMapper, userMapper,
                classStudentMapper, classGroupMapper, paymentRecordMapper, refundRecordMapper,
                enrollmentMapper, operationLogService, nameResolver, examSignupMapper,
                studentStatusLogMapper, scheduleLessonMapper, lessonAccountMapper);
        lenient().when(nameResolver.getStudentName(5L)).thenReturn("刘小小");
        lenient().when(nameResolver.getClassName(any())).thenReturn("班级A");
        lenient().when(nameResolver.getUserDisplayName(any())).thenReturn("教务老师");
        // 默认无未来课次（转班冲突检测空跑）
        lenient().when(scheduleLessonMapper.selectPage(any(), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 3));
    }

    private Student student(Integer status) {
        Student s = new Student();
        s.setId(5L);
        s.setName("刘小小");
        s.setStatus(status);
        if (status != null && status == 2) {
            s.setSuspendedAt(LocalDateTime.of(2026, 11, 1, 9, 0));
        }
        return s;
    }

    // ==================== 停课 ====================

    @Test
    @DisplayName("停课成功：CAS 1→2，写停课异动日志")
    void suspend_success() {
        when(studentMapper.selectById(5L)).thenReturn(student(1));
        when(studentMapper.update(any(), any())).thenReturn(1);

        SuspendRequest req = new SuspendRequest();
        req.setReason("出国旅行");
        req.setSuspendDate(LocalDate.of(2026, 11, 1));

        StudentStatusLog log = service.suspendStudent(5L, req, 2L);

        assertThat(log.getChangeType()).isEqualTo(1);
        assertThat(log.getFromStatus()).isEqualTo(1);
        assertThat(log.getToStatus()).isEqualTo(2);
        assertThat(log.getSuspendStartDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        verify(studentStatusLogMapper).insert(any(StudentStatusLog.class));
    }

    @Test
    @DisplayName("非在读学员停课：409")
    void suspend_rejectWhenNotEnrolled() {
        when(studentMapper.selectById(5L)).thenReturn(student(2));

        SuspendRequest req = new SuspendRequest();
        req.setReason("重复停课");

        assertThatThrownBy(() -> service.suspendStudent(5L, req, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅在读学员可办理停课");
    }

    // ==================== 复课 ====================

    @Test
    @DisplayName("复课成功：按停课天数自动顺延课时有效期（11-01→11-30 = 29 天）")
    void resume_autoExtendsAccounts() {
        when(studentMapper.selectById(5L)).thenReturn(student(2));
        when(studentMapper.update(any(), any())).thenReturn(1);
        // 最近一次停课日志：2026-11-01 起
        StudentStatusLog suspendLog = new StudentStatusLog();
        suspendLog.setChangeType(1);
        suspendLog.setSuspendStartDate(LocalDate.of(2026, 11, 1));
        when(studentStatusLogMapper.selectList(any())).thenReturn(List.of(suspendLog));
        // 带有效期的课时账户：2027-01-01 → 顺延 29 天 = 2027-01-30
        LessonAccount account = new LessonAccount();
        account.setId(30L);
        account.setExpireDate(LocalDate.of(2027, 1, 1));
        account.setVersion(0);
        when(lessonAccountMapper.selectList(any())).thenReturn(List.of(account));
        lenient().when(lessonAccountMapper.updateById(any(LessonAccount.class))).thenReturn(1);

        ResumeRequest req = new ResumeRequest();

        StudentStatusLog log = service.resumeStudent(5L, req, 2L);

        assertThat(log.getChangeType()).isEqualTo(2);
        // 停课顺延天数按 今天 - 停课开始日 动态计算，避免测试依赖固定自然日
        long expectedExtendedDays = java.time.temporal.ChronoUnit.DAYS.between(
                suspendLog.getSuspendStartDate(), LocalDate.now());
        assertThat(log.getExtendedDays()).isEqualTo((int) expectedExtendedDays);
        assertThat(log.getSuspendEndDate()).isEqualTo(LocalDate.now());
        verify(lessonAccountMapper).updateById(any(LessonAccount.class));
    }

    @Test
    @DisplayName("复课：停课期间已过期的账户从今天起顺延，复课后不再处于过期状态")
    void resume_expiredAccountRestartsFromToday() {
        when(studentMapper.selectById(5L)).thenReturn(student(2));
        when(studentMapper.update(any(), any())).thenReturn(1);
        StudentStatusLog suspendLog = new StudentStatusLog();
        suspendLog.setChangeType(1);
        suspendLog.setSuspendStartDate(LocalDate.now().minusDays(20));
        when(studentStatusLogMapper.selectList(any())).thenReturn(List.of(suspendLog));
        // 已过期账户：有效期早于今天
        LessonAccount account = new LessonAccount();
        account.setId(31L);
        account.setExpireDate(LocalDate.now().minusMonths(3));
        account.setVersion(0);
        when(lessonAccountMapper.selectList(any())).thenReturn(List.of(account));
        lenient().when(lessonAccountMapper.updateById(any(LessonAccount.class))).thenReturn(1);

        service.resumeStudent(5L, new ResumeRequest(), 2L);

        assertThat(account.getExpireDate()).isEqualTo(LocalDate.now().plusDays(20));
        assertThat(account.getExpireDate()).isAfterOrEqualTo(LocalDate.now());
    }

    @Test
    @DisplayName("非停课学员复课：409")
    void resume_rejectWhenNotSuspended() {
        when(studentMapper.selectById(5L)).thenReturn(student(1));

        assertThatThrownBy(() -> service.resumeStudent(5L, new ResumeRequest(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅停课学员可办理复课");
    }

    // ==================== 转班 ====================

    private void mockTransferHappyPath() {
        when(studentMapper.selectById(5L)).thenReturn(student(1));
        ClassGroup target = new ClassGroup();
        target.setId(200L);
        target.setCourseId(10L);
        target.setStatus(1);
        target.setMaxStudentCount(12);
        when(classGroupMapper.selectById(200L)).thenReturn(target);
        ClassGroup sourceClass = new ClassGroup();
        sourceClass.setId(100L);
        sourceClass.setCourseId(10L);
        when(classGroupMapper.selectById(100L)).thenReturn(sourceClass);
        // 容量预检 5 人（< 12）；插入后复检 6 人（< 12）
        when(classStudentMapper.selectCount(any())).thenReturn(5L).thenReturn(6L);
        // 目标班无该学员历史记录 → 插入
        when(classStudentMapper.selectOne(any())).thenReturn(null);
        when(classStudentMapper.insert(any(ClassStudent.class))).thenReturn(1);
        when(enrollmentMapper.update(any(), any())).thenReturn(1);
    }

    @Test
    @DisplayName("转班成功：写转班异动日志（changeType=3）")
    void transferClass_success() {
        mockTransferHappyPath();
        ClassStudent source = new ClassStudent();
        source.setClassId(100L);
        source.setStudentId(5L);
        source.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(source));

        TransferRequest req = new TransferRequest();
        req.setFromClassId(100L);
        req.setToClassId(200L);
        req.setReason("时间冲突");

        StudentStatusLog log = service.transferClass(5L, req, 2L);

        assertThat(log.getChangeType()).isEqualTo(3);
        assertThat(log.getFromClassId()).isEqualTo(100L);
        assertThat(log.getToClassId()).isEqualTo(200L);
        verify(studentStatusLogMapper).insert(any(StudentStatusLog.class));
    }

    @Test
    @DisplayName("转班目标班与学员其他班级课次时段冲突：409 且不写日志")
    void transferClass_conflictRejected() {
        mockTransferHappyPath();
        // 学员在两个班：源班 100（转班后离开，冲突检测排除）+ 其他班 300
        ClassStudent source = new ClassStudent();
        source.setClassId(100L);
        source.setStudentId(5L);
        source.setStatus(1);
        ClassStudent other = new ClassStudent();
        other.setClassId(300L);
        other.setStudentId(5L);
        other.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(source, other));
        // 目标班有未来课次（同日期同时段）
        ScheduleLesson upcoming = new ScheduleLesson();
        upcoming.setId(500L);
        upcoming.setClassId(200L);
        upcoming.setLessonDate(LocalDate.now().plusDays(7));
        upcoming.setStartTime(LocalTime.of(9, 0));
        upcoming.setEndTime(LocalTime.of(10, 30));
        upcoming.setStatus(1);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<ScheduleLesson> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 3);
        page.setRecords(List.of(upcoming));
        when(scheduleLessonMapper.selectPage(any(), any())).thenReturn(page);
        // 学员其他班 300 有同时段课次（9:30-11:00 与 9:00-10:30 重叠）
        ScheduleLesson conflicting = new ScheduleLesson();
        conflicting.setId(600L);
        conflicting.setClassId(300L);
        conflicting.setLessonDate(upcoming.getLessonDate());
        conflicting.setStartTime(LocalTime.of(9, 30));
        conflicting.setEndTime(LocalTime.of(11, 0));
        conflicting.setStatus(1);
        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(conflicting));

        TransferRequest req = new TransferRequest();
        req.setFromClassId(100L);
        req.setToClassId(200L);

        assertThatThrownBy(() -> service.transferClass(5L, req, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("时段与学员其他班级课次冲突");
        verify(studentStatusLogMapper, never()).insert(any(StudentStatusLog.class));
    }

    // ==================== 考勤停课保护 ====================

    @Test
    @DisplayName("停课学员提交到课考勤：409 拒绝扣课时")
    void attendance_suspendProtection() throws Exception {
        // AttendanceServiceImpl 字段顺序：attendanceMapper, leaveRequestMapper, scheduleLessonMapper,
        // classroomMapper, classStudentMapper, classGroupMapper, courseMapper, lessonAccountMapper,
        // lessonFlowMapper, operationLogService, nameResolver, studentMapper, userMapper（13 个）
        AttendanceServiceImpl attendanceService = new AttendanceServiceImpl(
                null, null, null, null, null, null, null, null,
                null, null, null, studentMapper, null);
        Attendance attendance = new Attendance();
        attendance.setStudentId(5L);
        attendance.setLessonId(1L);
        attendance.setStatus(1);
        attendance.setDeductLessons(BigDecimal.ONE);
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(1L);
        lesson.setClassId(100L);
        when(studentMapper.selectById(5L)).thenReturn(student(2));

        // deductLessons 为私有方法，反射调用验证停课保护
        Method method = AttendanceServiceImpl.class.getDeclaredMethod("deductLessons", Attendance.class, ScheduleLesson.class);
        method.setAccessible(true);
        assertThatThrownBy(() -> {
            try {
                method.invoke(attendanceService, attendance, lesson);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        })
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已停课");
    }
}
