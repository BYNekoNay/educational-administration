package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.SalaryRuleMapper;
import com.pzhu.eduadmin.modules.salary.service.SalaryService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.YearMonth;

import static org.junit.jupiter.api.Assertions.*;

/**
 * P0 关键路径集成测试：排课 → 考勤（全部提交自动结课）→ 结课状态 → 薪资核算。
 */
class LessonCompletionSalaryIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private SalaryRuleMapper salaryRuleMapper;
    @Autowired
    private SalaryService salaryService;

    @Test
    void scheduleAttendanceAutoCompleteThenSalary() {
        loginAs("SUPER_ADMIN");
        Long studentId = givenStudent("结课链路学员");
        Course course = givenCourse("结课链路课程", 10, "1000.00");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        givenClassStudent(classGroup.getId(), studentId, 1);
        LessonAccount account = givenAccount(studentId, course.getId(), "5", 0);
        ScheduleLesson lesson = givenLesson(classGroup.getId());

        Attendance attendance = new Attendance();
        attendance.setLessonId(lesson.getId());
        attendance.setStudentId(studentId);
        attendance.setStatus(1); // 到课
        attendanceService.submit(attendance);

        // 唯一活跃学员的考勤提交后，课次应自动完成
        ScheduleLesson completed = scheduleLessonMapper.selectById(lesson.getId());
        assertEquals(2, completed.getStatus(), "考勤全部提交后课次应自动结课");

        // 扣课正确，且流水为课消口径（change_type=2/source_type=2）
        LessonAccount after = lessonAccountMapper.selectById(account.getId());
        assertEquals(0, new BigDecimal("4").compareTo(after.getRemainingLessons()));
        assertEquals(1, flowsOf(account.getId()).size());
        assertEquals(2, flowsOf(account.getId()).get(0).getSourceType());
        assertEquals(2, flowsOf(account.getId()).get(0).getChangeType());

        // 薪资规则：该课程每节课 100 元
        SalaryRule rule = new SalaryRule();
        rule.setTeacherId(TEACHER_ID);
        rule.setCourseId(course.getId());
        rule.setLessonUnitPrice(new BigDecimal("100.00"));
        rule.setSubstituteRate(BigDecimal.ONE);
        salaryRuleMapper.insert(rule);

        String month = YearMonth.from(lesson.getLessonDate()).toString();
        TeacherSalary salary = salaryService.calculateSalary(month, TEACHER_ID, BigDecimal.ZERO);
        assertEquals(0, BigDecimal.ONE.compareTo(salary.getLessonCount()), "已完成且有考勤的主讲课次应计入薪资");
        assertEquals(0, new BigDecimal("100.00").compareTo(salary.getBaseAmount()));
        assertEquals(0, new BigDecimal("100.00").compareTo(salary.getTotalAmount()));
    }
}
