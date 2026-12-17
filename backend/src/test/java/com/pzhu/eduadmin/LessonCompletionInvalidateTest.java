package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * INC-84 / INC-150：课次失效时在途申请的收尾。
 *
 * <p>定时结课原本只收尾调课单与请假单；班级停用（课次批量置 3-已取消）走的是另一条入口，
 * 既不收尾在途申请，也不取消指向该课次的待补课记录，于是出现「课次已取消但请假单被批准后
 * 仍往该课次写考勤」「调课单永远停在待审批（点通过因课次状态非 1 被 409）」「补课完成照常扣课时」。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("课次失效收尾在途申请")
class LessonCompletionInvalidateTest {

    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private OperationLogService operationLogService;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private AttendanceMapper attendanceMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper teacherSalaryMapper;
    @Mock private ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    @Mock private LeaveRequestMapper leaveRequestMapper;
    @Mock private MakeupLessonMapper makeupLessonMapper;
    @Mock private NotificationService notificationService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(asst, ScheduleAdjustRequest.class);
        TableInfoHelper.initTableInfo(asst, LeaveRequest.class);
        TableInfoHelper.initTableInfo(asst, MakeupLesson.class);
        TableInfoHelper.initTableInfo(asst, Student.class);
        TableInfoHelper.initTableInfo(asst, User.class);
    }

    private LessonCompletionService service() {
        LessonCompletionService s = new LessonCompletionService(scheduleLessonMapper, operationLogService,
                classStudentMapper, attendanceMapper, studentMapper, teacherSalaryMapper);
        ReflectionTestUtils.setField(s, "scheduleAdjustRequestMapper", scheduleAdjustRequestMapper);
        ReflectionTestUtils.setField(s, "leaveRequestMapper", leaveRequestMapper);
        ReflectionTestUtils.setField(s, "makeupLessonMapper", makeupLessonMapper);
        ReflectionTestUtils.setField(s, "notificationService", notificationService);
        return s;
    }

    private ScheduleLesson lesson() {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(66L);
        lesson.setClassId(3L);
        lesson.setLessonDate(java.time.LocalDate.now().plusDays(3));
        lesson.setStartTime(java.time.LocalTime.of(14, 0));
        lesson.setStatus(3);
        return lesson;
    }

    @Test
    @DisplayName("失效调课单与请假单，并按传入原因留痕")
    void invalidate_marksAdjustAndLeaveWithCause() {
        ScheduleAdjustRequest adjust = new ScheduleAdjustRequest();
        adjust.setId(501L);
        adjust.setLessonId(66L);
        adjust.setStatus(1);
        adjust.setApplicantId(4L);
        adjust.setReason("教师出差");
        when(scheduleAdjustRequestMapper.selectList(any())).thenReturn(List.of(adjust));

        LeaveRequest leave = new LeaveRequest();
        leave.setId(701L);
        leave.setScheduleId(66L);
        leave.setStatus(1);
        leave.setParentUserId(7L);
        leave.setLessonDate(java.time.LocalDate.now().plusDays(3));
        when(leaveRequestMapper.selectList(any())).thenReturn(List.of(leave));

        when(scheduleAdjustRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(leaveRequestMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(notificationService.sendOnce(anyLong(), any(), anyString())).thenReturn(true);

        service().invalidatePendingRequests(lesson(), "课次已随班级停用取消");

        verify(scheduleAdjustRequestMapper).update(any(), any(LambdaUpdateWrapper.class));
        verify(leaveRequestMapper).update(any(), any(LambdaUpdateWrapper.class));
        // 两类申请各通知发起人一次，且文案如实写明失效原因（不是笼统的「课次已结束」）
        verify(notificationService).sendOnce(eq(4L), any(), org.mockito.ArgumentMatchers.startsWith("ADJUST_INVALID:501:"));
        verify(notificationService).sendOnce(eq(7L), any(), org.mockito.ArgumentMatchers.startsWith("LEAVE_INVALID:701:"));
        org.mockito.ArgumentCaptor<com.pzhu.eduadmin.modules.notification.entity.Notification> cap =
                org.mockito.ArgumentCaptor.forClass(com.pzhu.eduadmin.modules.notification.entity.Notification.class);
        verify(notificationService, times(2)).sendOnce(anyLong(), cap.capture(), anyString());
        assertThat(cap.getAllValues())
                .allMatch(n -> n.getContent().contains("课次已随班级停用取消"));
    }

    @Test
    @DisplayName("INC-150：指向该课次的待补课记录一并取消")
    void invalidate_cancelsPendingMakeups() {
        when(scheduleAdjustRequestMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(leaveRequestMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(makeupLessonMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(2);

        service().invalidatePendingRequests(lesson(), "课次已随班级停用取消");

        verify(makeupLessonMapper).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("V50：正常结课（status=2）不取消待补课记录")
    void invalidate_completedLessonKeepsPendingMakeups() {
        ScheduleLesson completed = lesson();
        completed.setStatus(2);
        when(scheduleAdjustRequestMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(leaveRequestMapper.selectList(any())).thenReturn(Collections.emptyList());

        service().invalidatePendingRequests(completed, "课次已结束");

        verify(makeupLessonMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("缺依赖时静默跳过，不影响结课主流程")
    void invalidate_withoutOptionalDeps_isNoop() {
        LessonCompletionService s = new LessonCompletionService(scheduleLessonMapper, operationLogService,
                classStudentMapper, attendanceMapper, studentMapper, teacherSalaryMapper);

        s.invalidatePendingRequests(lesson(), "课次已结束");

        verify(makeupLessonMapper, never()).update(any(), any(LambdaUpdateWrapper.class));
        verify(notificationService, never()).sendOnce(anyLong(), any(), anyString());
    }
}
