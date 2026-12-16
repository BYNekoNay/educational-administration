package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.service.MakeupServiceImpl;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * INC-161：补课完成的前置守卫与撤销还原。
 *
 * <p>此前「补课完成」只校验补课单自身状态 + 目标课次日期，不看目标课次是否还存在意义，
 * 也不看学员是否还在本课程在读，于是可以给一节已取消/已调走的课记到课；
 * 撤销完成时又把由请假改写来的考勤整行删掉，家长那条请假在考勤里凭空消失。</p>
 */
@MockitoSettings(strictness = Strictness.LENIENT)
class MakeupCompleteGuardTest {

    /** 与 {@code MakeupServiceImpl.MAKEUP_ATTEND_REMARK / MAKEUP_LEAVE_MARK} 保持一致（包内常量不可跨包引用）。 */
    private static final String MAKEUP_ATTEND_REMARK = "补课到课（不扣课时）";
    private static final String MAKEUP_LEAVE_MARK = "｜原请假备注：";

    @Mock private MakeupLessonMapper makeupLessonMapper;
    @Mock private LeaveRequestMapper leaveRequestMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassroomMapper classroomMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private EntityNameResolver nameResolver;
    @Mock private OperationLogService operationLogService;
    @Mock private AttendanceMapper attendanceMapper;

    private MakeupServiceImpl service;

    @org.junit.jupiter.api.BeforeAll
    static void initLambdaCache() {
        com.baomidou.mybatisplus.core.MybatisConfiguration cfg =
                new com.baomidou.mybatisplus.core.MybatisConfiguration();
        org.apache.ibatis.builder.MapperBuilderAssistant asst =
                new org.apache.ibatis.builder.MapperBuilderAssistant(cfg, "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(asst, MakeupLesson.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(asst, ClassGroup.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(asst,
                com.pzhu.eduadmin.modules.course.entity.ClassStudent.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(asst, Attendance.class);
    }

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new MakeupServiceImpl(makeupLessonMapper, leaveRequestMapper, scheduleLessonMapper,
                classGroupMapper, classroomMapper, classStudentMapper, parentStudentMapper,
                nameResolver, operationLogService);
        ReflectionTestUtils.setField(service, "attendanceMapper", attendanceMapper);
    }

    private MakeupLesson pendingMakeup() {
        MakeupLesson m = new MakeupLesson();
        m.setId(9L);
        m.setStudentId(5L);
        m.setCourseId(7L);
        m.setLeaveRequestId(3L);
        m.setTargetScheduleId(50L);
        m.setStatus(0);
        when(makeupLessonMapper.selectById(9L)).thenReturn(m);
        return m;
    }

    private void targetLesson(int status) {
        ScheduleLesson target = new ScheduleLesson();
        target.setId(50L);
        target.setClassId(100L);
        target.setLessonDate(LocalDate.now().minusDays(1));
        target.setStatus(status);
        when(scheduleLessonMapper.selectById(50L)).thenReturn(target);
    }

    @Test
    @DisplayName("INC-161：目标课次已取消（3）时补课不能标记完成：409")
    void completeMakeup_rejectsCancelledTargetLesson() {
        pendingMakeup();
        targetLesson(3);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.completeMakeup(9L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("补课目标课次已取消");
        verify(makeupLessonMapper, never()).update(isNull(), any());
    }

    @Test
    @DisplayName("INC-161：目标课次已调课（4）时补课不能标记完成：409")
    void completeMakeup_rejectsRescheduledTargetLesson() {
        pendingMakeup();
        targetLesson(4);
        when(classStudentMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> service.completeMakeup(9L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("补课目标课次已调课");
    }

    @Test
    @DisplayName("INC-161：学员已不在本课程任何班级（转课/退班）时不能完成补课：409")
    void completeMakeup_rejectsStudentOutsideCourse() {
        pendingMakeup();
        targetLesson(2);
        // 第一次=任意在读班级（仍在校），第二次=目标班级（否），第三次=本课程班级（否）
        when(classStudentMapper.selectCount(any())).thenReturn(1L, 0L, 0L);
        ClassGroup group = new ClassGroup();
        group.setId(200L);
        when(classGroupMapper.selectList(any())).thenReturn(List.of(group));

        assertThatThrownBy(() -> service.completeMakeup(9L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已不在本课程的任何在读班级");
    }

    @Test
    @DisplayName("INC-161：撤销完成时把由请假改写的考勤还原为请假，而不是整行删除")
    void revokeComplete_restoresOriginalLeaveAttendance() {
        MakeupLesson makeup = new MakeupLesson();
        makeup.setId(9L);
        makeup.setStudentId(5L);
        makeup.setCourseId(7L);
        makeup.setLeaveRequestId(3L);
        makeup.setTargetScheduleId(50L);
        makeup.setStatus(1);
        when(makeupLessonMapper.selectById(9L)).thenReturn(makeup);
        when(makeupLessonMapper.update(isNull(), any())).thenReturn(1);
        when(makeupLessonMapper.selectCount(any())).thenReturn(0L);

        Attendance overwritten = new Attendance();
        overwritten.setId(700L);
        overwritten.setStatus(1);
        overwritten.setRemark(MAKEUP_ATTEND_REMARK + MAKEUP_LEAVE_MARK + "孩子发烧，家长代请假");
        when(attendanceMapper.selectOne(any())).thenReturn(overwritten);

        service.revokeComplete(9L, 2L, "误点完成");

        verify(attendanceMapper, never()).deleteById(any(Attendance.class));
        // 还原走 update(null, wrapper)：状态回 3-请假、备注恢复原文（wrapper 内容由 SQL 侧断言，此处验调用形态）
        verify(attendanceMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("INC-161：补课新增的纯到课考勤（无请假来源）撤销时仍然删除")
    void revokeComplete_deletesPureMakeupAttendance() {
        MakeupLesson makeup = new MakeupLesson();
        makeup.setId(9L);
        makeup.setStudentId(5L);
        makeup.setTargetScheduleId(50L);
        makeup.setStatus(1);
        when(makeupLessonMapper.selectById(9L)).thenReturn(makeup);
        when(makeupLessonMapper.update(isNull(), any())).thenReturn(1);
        when(makeupLessonMapper.selectCount(any())).thenReturn(0L);

        Attendance pure = new Attendance();
        pure.setId(701L);
        pure.setStatus(1);
        pure.setRemark(MAKEUP_ATTEND_REMARK);
        when(attendanceMapper.selectOne(any())).thenReturn(pure);

        service.revokeComplete(9L, 2L, "误点完成");

        verify(attendanceMapper).deleteById(701L);
        verify(attendanceMapper, never()).update(isNull(), any());
    }
}
