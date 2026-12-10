package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.attendance.controller.TeacherAttendanceController;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.service.MakeupService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V25：教师端插班补课名单与完成补课的课次归属校验。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("教师端插班补课")
class TeacherAttendanceMakeupTest {

    @Mock private AttendanceService attendanceService;
    @Mock private ScheduleService scheduleService;
    @Mock private LeaveRequestService leaveRequestService;
    @Mock private ParentNotifyService parentNotifyService;
    @Mock private MakeupService makeupService;

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    private TeacherAttendanceController controller() {
        return new TeacherAttendanceController(attendanceService, scheduleService,
                leaveRequestService, parentNotifyService, makeupService, null);
    }

    private MakeupVO makeup(long targetScheduleId) {
        MakeupVO vo = new MakeupVO();
        vo.setId(9L);
        vo.setStudentId(5L);
        vo.setTargetScheduleId(targetScheduleId);
        vo.setStatus(0);
        return vo;
    }

    @Test
    @DisplayName("教师查看本节补课名单：校验课次归属并返回列表")
    void listMakeups_success() {
        CurrentUserHolder.set(new LoginUser(2L, "teacher", "TEACHER"));
        when(makeupService.listByTargetSchedule(50L)).thenReturn(List.of(makeup(50L)));

        Result<List<MakeupVO>> result = controller().lessonMakeups(50L);

        verify(attendanceService).checkTeacherLessonOwnership(50L);
        assertThat(result.getData()).hasSize(1);
        assertThat(result.getData().get(0).getStudentId()).isEqualTo(5L);
    }

    @Test
    @DisplayName("非本人课次完成补课：403 且不调用完成")
    void completeMakeup_notOwner() {
        CurrentUserHolder.set(new LoginUser(3L, "other", "TEACHER"));
        when(makeupService.getMakeup(9L)).thenReturn(makeup(50L));
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(50L);
        lesson.setTeacherId(2L);
        when(scheduleService.getLessonById(50L)).thenReturn(lesson);

        assertThatThrownBy(() -> controller().completeMakeup(9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("该补课课次不属于您");
        org.mockito.Mockito.verify(makeupService, org.mockito.Mockito.never())
                .completeMakeup(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("本人课次完成补课：调用完成并发送 MAKEUP_COMPLETED 通知")
    void completeMakeup_successAndNotify() {
        CurrentUserHolder.set(new LoginUser(2L, "teacher", "TEACHER"));
        MakeupVO pending = makeup(50L);
        when(makeupService.getMakeup(9L)).thenReturn(pending);
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(50L);
        lesson.setTeacherId(2L);
        when(scheduleService.getLessonById(50L)).thenReturn(lesson);
        MakeupVO completed = makeup(50L);
        completed.setStatus(1);
        when(makeupService.completeMakeup(9L, 2L)).thenReturn(completed);

        Result<MakeupVO> result = controller().completeMakeup(9L);

        assertThat(result.getData().getStatus()).isEqualTo(1);
        verify(makeupService).completeMakeup(9L, 2L);
        verify(parentNotifyService).notifyMakeupCompleted(completed);
    }
}
