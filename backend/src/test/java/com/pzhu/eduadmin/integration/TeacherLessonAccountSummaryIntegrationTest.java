package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 教师考勤名单课时账户字段 + 家长端历史欠费汇总。
 */
@DisplayName("移动端考勤与缴费摘要")
class TeacherLessonAccountSummaryIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private FinanceService financeService;

    @Test
    @DisplayName("课次学员名单返回剩余课时、到期日与历史欠费")
    void lessonStudentsCarryAccountAndArrears() {
        Long studentId = givenStudent("学员账户");
        Course course = givenCourse("钢琴一对一", 20, "4000");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        givenClassStudent(classGroup.getId(), studentId, 1);
        ScheduleLesson lesson = givenLesson(classGroup.getId());

        LessonAccount account = givenAccount(studentId, course.getId(), "5", 0);
        Attendance arrear = new Attendance();
        arrear.setLessonId(lesson.getId());
        arrear.setStudentId(studentId);
        arrear.setStatus(1);
        arrear.setDeductLessons(BigDecimal.ZERO);
        arrear.setRequiredLessons(BigDecimal.ONE);
        arrear.setArrearLessons(new BigDecimal("2"));
        attendanceMapper.insert(arrear);

        List<ClassStudent> students = attendanceService.getLessonStudents(lesson.getId());
        assertThat(students).hasSize(1);
        ClassStudent row = students.get(0);
        assertThat(row.getRemainingLessons()).isEqualByComparingTo("5");
        assertThat(row.getExpireDate()).isEqualTo(account.getExpireDate());
        assertThat(row.getArrears()).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("家长端历史欠费汇总课时与金额")
    void studentArrearsSummary() {
        Long studentId = givenStudent("欠费学员");
        Course course = givenCourse("声乐小班", 10, "2000");
        ClassGroup classGroup = givenClassGroup(course.getId(), 8);
        ScheduleLesson lesson = givenLesson(classGroup.getId());

        Attendance arrear = new Attendance();
        arrear.setLessonId(lesson.getId());
        arrear.setStudentId(studentId);
        arrear.setStatus(1);
        arrear.setDeductLessons(BigDecimal.ZERO);
        arrear.setRequiredLessons(BigDecimal.ONE);
        arrear.setArrearLessons(new BigDecimal("3"));
        attendanceMapper.insert(arrear);

        Map<String, Object> summary = financeService.getStudentArrears(studentId);
        assertThat((BigDecimal) summary.get("arrearLessons")).isEqualByComparingTo("3");
        // 2000 / 10 = 200 元/课时，3 课时欠费 = 600 元
        assertThat((BigDecimal) summary.get("arrearAmount")).isEqualByComparingTo("600.00");
        assertThat(summary.get("hasArrears")).isEqualTo(true);
    }
}
