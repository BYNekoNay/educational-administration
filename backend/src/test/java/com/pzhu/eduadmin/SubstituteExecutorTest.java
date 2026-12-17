package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryAdjustmentMapper;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryRuleMapper;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.salary.service.SalaryServiceImpl;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.ClassroomService;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleConflictService;
import com.pzhu.eduadmin.modules.schedule.service.SubstituteExecutor;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.common.EntityNameResolver;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 共享代课执行器（V22）单元测试：落库链路、冲突拦截、家长通知、薪资代课计入。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("共享代课执行器")
class SubstituteExecutorTest {

    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private UserMapper userMapper;
    @Mock private ScheduleConflictService scheduleConflictService;
    @Mock private ClassroomService classroomService;
    @Mock private AttendanceService attendanceService;
    @Mock private ParentNotifyService parentNotifyService;

    private SubstituteExecutor executor;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, Attendance.class);
        TableInfoHelper.initTableInfo(asst, SalaryRule.class);
        TableInfoHelper.initTableInfo(asst, TeacherSalary.class);
        TableInfoHelper.initTableInfo(asst, ClassGroup.class);
    }

    private void initExecutor() {
        executor = new SubstituteExecutor(scheduleLessonMapper, userMapper, scheduleConflictService,
                classroomService, attendanceService, parentNotifyService);
    }

    private ScheduleLesson oldLesson() {
        ScheduleLesson old = new ScheduleLesson();
        old.setId(10L);
        old.setClassId(1L);
        old.setTeacherId(4L);
        old.setClassroomId(1L);
        old.setLessonDate(LocalDate.of(2026, 12, 5));
        old.setStartTime(LocalTime.of(9, 0));
        old.setEndTime(LocalTime.of(10, 30));
        old.setStatus(1);
        old.setPeriodId(1L);
        old.setPeriodCount(2);
        return old;
    }

    private User targetTeacher(Long id) {
        User u = new User();
        u.setId(id);
        u.setRealName("周老师");
        u.setRoleCode("TEACHER");
        u.setStatus(1);
        return u;
    }

    @Test
    @DisplayName("代课落库：新课次带 source_lesson_id、教师替换、时间继承、事务后通知家长")
    void executeSubstitute_createsNewLessonAndNotifies() {
        initExecutor();
        ScheduleLesson old = oldLesson();
        when(userMapper.selectById(16L)).thenReturn(targetTeacher(16L));
        when(scheduleConflictService.checkConflict(any())).thenReturn(List.of());
        when(scheduleLessonMapper.update(any(), any())).thenReturn(1);
        doAnswer(inv -> {
            inv.getArgument(0, ScheduleLesson.class).setId(99L);
            return 1;
        }).when(scheduleLessonMapper).insert(any(ScheduleLesson.class));

        ScheduleLesson result = executor.executeSubstitute(old, 16L, 1L, null, 4L);

        assertThat(result.getId()).isEqualTo(99L);
        ArgumentCaptor<ScheduleLesson> captor = ArgumentCaptor.forClass(ScheduleLesson.class);
        verify(scheduleLessonMapper).insert(captor.capture());
        ScheduleLesson inserted = captor.getValue();
        assertThat(inserted.getSourceLessonId()).isEqualTo(10L);
        assertThat(inserted.getTeacherId()).isEqualTo(16L);
        assertThat(inserted.getLessonDate()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(inserted.getStartTime()).isEqualTo(LocalTime.of(9, 0));
        assertThat(inserted.getEndTime()).isEqualTo(LocalTime.of(10, 30));
        assertThat(inserted.getStatus()).isEqualTo(1);
        // 原课次已扣课时的考勤回冲
        verify(attendanceService).reverseDeductByLessonId(10L, 1L);
        // 无事务上下文时立即通知（有事务时由 afterCommit 派发）
        verify(parentNotifyService).notifySubstitute(old, result, null);
    }

    @Test
    @DisplayName("代课冲突：CAS 先翻转原课次（避免自冲突），冲突检测失败时不落库")
    void executeSubstitute_conflictRejected() {
        initExecutor();
        ScheduleLesson old = oldLesson();
        when(userMapper.selectById(16L)).thenReturn(targetTeacher(16L));
        when(scheduleConflictService.checkConflict(any()))
                .thenReturn(List.of("教师在该时段已有课次"));
        when(scheduleLessonMapper.update(any(), any())).thenReturn(1);

        assertThatThrownBy(() -> executor.executeSubstitute(old, 16L, 1L, null, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("代课冲突");

        // INC-56/INC-02：CAS 已提前到冲突检测之前（事务回滚负责复原），因此 update 会被调用一次，
        // 但冲突时绝不插入新课次
        verify(scheduleLessonMapper, times(1)).update(any(), any());
        verify(scheduleLessonMapper, never()).insert(any(ScheduleLesson.class));
    }

    @Test
    @DisplayName("代课教师停用 / 与原教师相同：拒绝")
    void executeSubstitute_invalidTeacherRejected() {
        initExecutor();
        ScheduleLesson old = oldLesson();
        User disabled = targetTeacher(16L);
        disabled.setStatus(0);
        when(userMapper.selectById(16L)).thenReturn(disabled);

        assertThatThrownBy(() -> executor.executeSubstitute(old, 16L, 1L, null, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("停用");
        assertThatThrownBy(() -> executor.executeSubstitute(old, 4L, 1L, null, 4L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能与原课次教师相同");
        verify(scheduleLessonMapper, never()).insert(any(ScheduleLesson.class));
    }

    @Test
    @DisplayName("新链路生成的代课课次可被 SalaryServiceImpl 计入 substituteAmount，并按连堂数累计课时与课时费")
    void generatedSubstituteLesson_countsInSalary() {
        initExecutor();
        when(userMapper.selectById(16L)).thenReturn(targetTeacher(16L));
        when(scheduleConflictService.checkConflict(any())).thenReturn(List.of());
        when(scheduleLessonMapper.update(any(), any())).thenReturn(1);
        ScheduleLesson old = oldLesson();
        ScheduleLesson newLesson = new ScheduleLesson();
        newLesson.setId(99L);
        newLesson.setClassId(1L);
        newLesson.setTeacherId(16L);
        newLesson.setClassroomId(1L);
        newLesson.setLessonDate(old.getLessonDate());
        newLesson.setStartTime(old.getStartTime());
        newLesson.setEndTime(old.getEndTime());
        newLesson.setStatus(1);
        newLesson.setSourceLessonId(10L);
        doAnswer(inv -> 1).when(scheduleLessonMapper).insert(any(ScheduleLesson.class));

        ScheduleLesson generated = executor.executeSubstitute(old, 16L, 1L, 8L, 4L);
        // 模拟后续课次完成
        generated.setId(99L);
        generated.setStatus(2);

        // ---- SalaryServiceImpl：仅用生成的课次作为代课来源 ----
        SalaryRuleMapper ruleMapper = mock(SalaryRuleMapper.class);
        TeacherSalaryMapper salaryMapper = mock(TeacherSalaryMapper.class);
        SalaryAdjustmentMapper adjustmentMapper = mock(SalaryAdjustmentMapper.class);
        AttendanceMapper attendanceMapper = mock(AttendanceMapper.class);
        ClassGroupMapper classGroupMapper = mock(ClassGroupMapper.class);
        OperationLogService operationLogService = mock(OperationLogService.class);
        EntityNameResolver nameResolver = mock(EntityNameResolver.class);
        CourseMapper courseMapper = mock(CourseMapper.class);
        ScheduleLessonMapper salaryLessonMapper = mock(ScheduleLessonMapper.class);
        UserMapper salaryUserMapper = mock(UserMapper.class);

        SalaryServiceImpl salaryService = new SalaryServiceImpl(ruleMapper, salaryMapper,
                adjustmentMapper, salaryLessonMapper, attendanceMapper, operationLogService,
                nameResolver, salaryUserMapper, courseMapper, classGroupMapper);

        SalaryRule rule = new SalaryRule();
        rule.setId(1L);
        rule.setTeacherId(16L);
        rule.setCourseId(1L);
        rule.setLessonUnitPrice(new BigDecimal("100"));
        rule.setSubstituteRate(new BigDecimal("0.80"));
        Attendance attendance = new Attendance();
        attendance.setLessonId(99L);
        attendance.setStatus(1);

        when(salaryLessonMapper.selectList(any())).thenReturn(List.of(), List.of(generated));
        when(attendanceMapper.selectList(any())).thenReturn(List.of(attendance));
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule));
        when(classGroupMapper.selectCourseIdByIdIncludeDeleted(1L)).thenReturn(1L);
        when(salaryMapper.selectOne(any())).thenReturn(null);
        when(salaryMapper.insert(any(TeacherSalary.class))).thenReturn(1);

        TeacherSalary salary = salaryService.calculateSalary("2026-12", 16L, BigDecimal.ZERO);

        // 原课次 periodCount=2，代课课次继承连堂数：100 × 0.80 × 2 = 160，累计 2 课时
        assertThat(salary.getSubstituteCount()).isEqualByComparingTo(new BigDecimal("2"));
        assertThat(salary.getSubstituteAmount()).isEqualByComparingTo(new BigDecimal("160.00"));
        assertThat(salary.getSubstituteAmount()).isGreaterThan(BigDecimal.ZERO);
    }
}
