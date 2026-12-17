package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("V51：教师请假审批与列表只按本人课次授权")
class LeaveRequestTeacherScopeIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private LeaveRequestService leaveRequestService;
    @Autowired
    private LeaveRequestMapper leaveRequestMapper;

    private ScheduleLesson lesson(Long classId, Long teacherId, LocalDate date) {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setClassId(classId);
        lesson.setTeacherId(teacherId);
        lesson.setClassroomId(1L);
        lesson.setLessonDate(date);
        lesson.setStartTime(LocalTime.of(14, 0));
        lesson.setEndTime(LocalTime.of(15, 0));
        lesson.setStatus(1);
        scheduleLessonMapper.insert(lesson);
        return lesson;
    }

    private LeaveRequest leave(Long studentId, Long scheduleId, LocalDate date, int status) {
        LeaveRequest lr = new LeaveRequest();
        lr.setStudentId(studentId);
        lr.setParentUserId(PARENT_ID);
        lr.setLessonDate(date);
        lr.setScheduleId(scheduleId);
        lr.setReason("测试请假");
        lr.setStatus(status);
        leaveRequestMapper.insert(lr);
        return lr;
    }

    @Test
    @DisplayName("同一天同班学员向其他教师请假：教师 A 审批/撤销均 403，列表不可见")
    void teacherCannotAuditOrListOtherTeachersLessonLeave() {
        Long studentId = givenStudent("跨教师请假学员");
        LocalDate date = LocalDate.now().plusDays(3);

        Course courseA = givenCourse("教师A课程", 10, "1000.00");
        ClassGroup groupA = givenClassGroup(courseA.getId(), 10);
        groupA.setTeacherId(101L);
        classGroupMapper.updateById(groupA);
        givenClassStudent(groupA.getId(), studentId, 1);
        ScheduleLesson lessonA = lesson(groupA.getId(), 101L, date);

        Course courseB = givenCourse("教师B课程", 10, "1000.00");
        ClassGroup groupB = givenClassGroup(courseB.getId(), 10);
        groupB.setTeacherId(102L);
        classGroupMapper.updateById(groupB);
        ScheduleLesson lessonB = lesson(groupB.getId(), 102L, date);

        LeaveRequest otherTeacherLeave = leave(studentId, lessonB.getId(), date, 1);
        LeaveRequest ownLeave = leave(studentId, lessonA.getId(), date, 1);
        LeaveRequest legacyOwnLeave = leave(studentId, null, date, 1);

        // 已绑定课次：严格按 lesson.teacher_id 判断，不能回落到同一天的同班兜底
        assertThatThrownBy(() -> leaveRequestService.auditByTeacher(
                otherTeacherLeave.getId(), 2, 101L, "越权审批"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));

        otherTeacherLeave.setStatus(2);
        leaveRequestMapper.updateById(otherTeacherLeave);
        assertThatThrownBy(() -> leaveRequestService.revokeApprovalByTeacher(
                otherTeacherLeave.getId(), 101L, "越权撤销"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(403));

        // 教师 A 的列表只包含自己的课次请假 + 历史无课次且当天本人有课的请假
        Page<LeaveRequest> page = leaveRequestService.pageByTeacher(101L, 1, 20);
        assertThat(page.getRecords()).extracting(LeaveRequest::getId)
                .contains(ownLeave.getId(), legacyOwnLeave.getId())
                .doesNotContain(otherTeacherLeave.getId());
    }
}