package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.dto.BatchFailure;
import com.pzhu.eduadmin.common.dto.BatchIdsRequest;
import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.enrollment.controller.EnrollmentController;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.exam.controller.ExamController;
import com.pzhu.eduadmin.modules.exam.dto.ExamBatchCertificateRequest;
import com.pzhu.eduadmin.modules.exam.dto.ExamBatchScoreRequest;
import com.pzhu.eduadmin.modules.exam.entity.ExamLevel;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamLevelMapper;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.salary.controller.SalaryController;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1 后端核心集成测试（真实 Spring 上下文 + H2）：
 * 学员列表筛选与增强字段、报名批量通过、薪资批量确认/发放、考级批量录成绩/发证、排课筛选。
 */
@DisplayName("P1 后端增强集成测试")
class P1BackendEnhancementIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private EnrollmentController enrollmentController;
    @Autowired
    private SalaryController salaryController;
    @Autowired
    private ExamController examController;
    @Autowired
    private ScheduleService scheduleService;
    @Autowired
    private TeacherSalaryMapper teacherSalaryMapper;
    @Autowired
    private ExamLevelMapper examLevelMapper;
    @Autowired
    private ExamSignupMapper examSignupMapper;
    @Autowired
    private EnrollmentContractMapper enrollmentContractMapper;

    // ==================== 1. 学员列表筛选 + 增强字段 ====================

    @Test
    @DisplayName("学员列表：状态/班级/教师筛选生效，剩余课时/欠费/最近上课/合同状态批量回填")
    void studentListSupportsFiltersAndEnrichedFields() {
        Course course = givenCourse("列表增强课程", 10, "1000.00");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        Long studentA = givenStudent("增强学员A");
        Long studentB = givenStudent("增强学员B");
        givenClassStudent(classGroup.getId(), studentA, 1);
        givenClassStudent(classGroup.getId(), studentB, 1);
        // 学员B 停课
        Student b = studentMapper.selectById(studentB);
        b.setStatus(2);
        studentMapper.updateById(b);

        // 剩余课时：6
        LessonAccount account = givenAccount(studentA, course.getId(), "6", 0);
        assertThat(account.getRemainingLessons()).isEqualByComparingTo("6");
        // 欠费课时：2，最近课次：昨天
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        Attendance attendance = new Attendance();
        attendance.setLessonId(lesson.getId());
        attendance.setStudentId(studentA);
        attendance.setStatus(1);
        attendance.setDeductLessons(BigDecimal.ZERO);
        attendance.setRequiredLessons(BigDecimal.ONE);
        attendance.setArrearLessons(new BigDecimal("2"));
        attendanceMapper.insert(attendance);
        // 最新合同：已签署
        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(1L);
        contract.setStudentId(studentA);
        contract.setFileUrl("/api/files/contract.pdf");
        contract.setStatus(2);
        enrollmentContractMapper.insert(contract);

        Page<Student> page = studentService.pageStudents(1, 10, null,
                1, classGroup.getId(), TEACHER_ID, null, null);
        Student found = page.getRecords().stream()
                .filter(s -> s.getId().equals(studentA)).findFirst().orElseThrow();
        assertThat(found.getRemainingLessons()).isEqualByComparingTo("6");
        assertThat(found.getArrears()).isEqualByComparingTo("2");
        assertThat(found.getLastLessonDate()).isEqualTo(lesson.getLessonDate().toString());
        assertThat(found.getContractStatus()).isEqualTo("SIGNED");
        // status=1 过滤掉停课学员
        assertThat(page.getRecords()).extracting(Student::getId).doesNotContain(studentB);

        // 班级筛选（不带状态）返回两名学员
        Page<Student> byClass = studentService.pageStudents(1, 10, null,
                null, classGroup.getId(), null, null, null);
        assertThat(byClass.getRecords()).extracting(Student::getId)
                .containsExactlyInAnyOrder(studentA, studentB);

        // 状态筛选：停课学员
        Page<Student> suspended = studentService.pageStudents(1, 10, null,
                2, null, null, null, null);
        assertThat(suspended.getRecords()).extracting(Student::getId)
                .contains(studentB).doesNotContain(studentA);

        // 教师筛选命中该班学员
        Page<Student> byTeacher = studentService.pageStudents(1, 10, null,
                null, null, TEACHER_ID, null, null);
        assertThat(byTeacher.getRecords()).extracting(Student::getId)
                .contains(studentA, studentB);

        // 不存在教师 → 空结果
        Page<Student> byUnknownTeacher = studentService.pageStudents(1, 10, null,
                null, null, 123456L, null, null);
        assertThat(byUnknownTeacher.getRecords()).isEmpty();
    }

    // ==================== 2. 报名批量通过 ====================

    @Test
    @DisplayName("报名批量通过：仅待审核可通过，单条失败（已审核/不存在）不影响其他记录")
    void batchApproveEnrollmentsHandlesEachIndependently() {
        loginAs("EDU_ADMIN");
        Course course1 = givenCourse("批量报名课程1", 10, "1000.00");
        ClassGroup group1 = givenClassGroup(course1.getId(), 10);
        Long student1 = givenStudent("批量报名学员1");
        Enrollment pending1 = enrollmentService.create(newEnrollment(student1, course1.getId(), group1.getId()));

        Course course2 = givenCourse("批量报名课程2", 10, "1000.00");
        ClassGroup group2 = givenClassGroup(course2.getId(), 10);
        Long student2 = givenStudent("批量报名学员2");
        Enrollment pending2 = enrollmentService.create(newEnrollment(student2, course2.getId(), group2.getId()));

        // 已审核通过的记录与不存在的 ID 作为失败项
        Long student3 = givenStudent("批量报名学员3");
        Enrollment already = enrollmentService.create(newEnrollment(student3, course1.getId(), group1.getId()));
        enrollmentService.audit(already.getId(), 2, AUDITOR_ID, "此前已审核");

        BatchIdsRequest request = new BatchIdsRequest();
        request.setIds(List.of(pending1.getId(), pending2.getId(), already.getId(), 999999L));
        BatchResult result = enrollmentController.batchApprove(request).getData();

        assertThat(result.getSuccessCount()).isEqualTo(2);
        assertThat(result.getFailCount()).isEqualTo(2);
        assertThat(result.getFailures()).extracting(BatchFailure::getId)
                .contains(already.getId(), 999999L);
        assertThat(enrollmentMapper.selectById(pending1.getId()).getStatus()).isEqualTo(2);
        assertThat(enrollmentMapper.selectById(pending2.getId()).getStatus()).isEqualTo(2);
    }

    // ==================== 3. 薪资批量确认 / 发放 ====================

    @Test
    @DisplayName("薪资批量确认与批量发放：逐条独立处理并返回成功/失败统计")
    void batchConfirmAndPaySalaries() {
        loginAs("FINANCE");
        TeacherSalary salaryA = givenSalary(11L, "2026-11", 1);
        TeacherSalary salaryB = givenSalary(12L, "2026-11", 1);
        TeacherSalary salaryConfirmed = givenSalary(13L, "2026-11", 2);

        BatchIdsRequest confirmRequest = new BatchIdsRequest();
        confirmRequest.setIds(List.of(salaryA.getId(), salaryB.getId(), salaryConfirmed.getId(), 999999L));
        BatchResult confirmResult = salaryController.batchConfirm(confirmRequest).getData();
        // A/B 待确认 → 成功；C 已确认 → 失败；不存在 → 失败
        assertThat(confirmResult.getSuccessCount()).isEqualTo(2);
        assertThat(confirmResult.getFailCount()).isEqualTo(2);
        assertThat(teacherSalaryMapper.selectById(salaryA.getId()).getStatus()).isEqualTo(2);
        assertThat(teacherSalaryMapper.selectById(salaryB.getId()).getStatus()).isEqualTo(2);

        BatchIdsRequest payRequest = new BatchIdsRequest();
        payRequest.setIds(List.of(salaryA.getId(), salaryB.getId(), salaryConfirmed.getId(), 999999L));
        BatchResult payResult = salaryController.batchPay(payRequest).getData();
        // 三条均已确认 → 成功；不存在 → 失败
        assertThat(payResult.getSuccessCount()).isEqualTo(3);
        assertThat(payResult.getFailCount()).isEqualTo(1);
        assertThat(teacherSalaryMapper.selectById(salaryA.getId()).getStatus()).isEqualTo(3);
        assertThat(teacherSalaryMapper.selectById(salaryB.getId()).getStatus()).isEqualTo(3);
        assertThat(teacherSalaryMapper.selectById(salaryConfirmed.getId()).getStatus()).isEqualTo(3);
    }

    // ==================== 4. 考级批量录成绩 / 发证 ====================

    @Test
    @DisplayName("考级批量录成绩与批量发证：复用单条状态机，逐条统计成功失败")
    void batchExamScoreAndCertificate() {
        loginAs("EDU_ADMIN");
        ExamLevel level = new ExamLevel();
        level.setName("钢琴考级");
        level.setLevelName("三级");
        level.setFee(BigDecimal.ZERO);
        examLevelMapper.insert(level);

        Long student1 = givenStudent("考级学员1");
        Long student2 = givenStudent("考级学员2");
        ExamSignup signup1 = givenSignup(level.getId(), student1);
        ExamSignup signup2 = givenSignup(level.getId(), student2);

        ExamBatchScoreRequest scoreRequest = new ExamBatchScoreRequest();
        ExamBatchScoreRequest.Item good = new ExamBatchScoreRequest.Item();
        good.setSignupId(signup1.getId());
        good.setScore(new BigDecimal("95"));
        ExamBatchScoreRequest.Item noScore = new ExamBatchScoreRequest.Item();
        noScore.setSignupId(signup2.getId());
        ExamBatchScoreRequest.Item missing = new ExamBatchScoreRequest.Item();
        missing.setSignupId(999999L);
        missing.setScore(new BigDecimal("80"));
        scoreRequest.setItems(List.of(good, noScore, missing));

        BatchResult scoreResult = examController.batchScore(scoreRequest).getData();
        assertThat(scoreResult.getSuccessCount()).isEqualTo(1);
        assertThat(scoreResult.getFailCount()).isEqualTo(2);
        ExamSignup scored = examSignupMapper.selectById(signup1.getId());
        assertThat(scored.getStatus()).isEqualTo(2);
        assertThat(scored.getScore()).isEqualByComparingTo("95");

        ExamBatchCertificateRequest certRequest = new ExamBatchCertificateRequest();
        certRequest.setSignupIds(List.of(signup1.getId(), signup2.getId(), 999999L));
        BatchResult certResult = examController.batchCertificate(certRequest).getData();
        // signup1 已考试 → 发证成功；signup2 仍为已报名 → 失败；不存在 → 失败
        assertThat(certResult.getSuccessCount()).isEqualTo(1);
        assertThat(certResult.getFailCount()).isEqualTo(2);
        ExamSignup issued = examSignupMapper.selectById(signup1.getId());
        assertThat(issued.getStatus()).isEqualTo(3);
        assertThat(issued.getCertificateNo()).startsWith("CERT");
        assertThat(issued.getCertificateIssuedAt()).isNotNull();
    }

    // ==================== 5. 排课列表筛选 ====================

    @Test
    @DisplayName("排课列表：日期区间/教师/班级/状态筛选均生效")
    void scheduleListSupportsDateRangeTeacherClassStatusFilters() {
        Course course = givenCourse("排课筛选课程", 10, "1000.00");
        ClassGroup group1 = givenClassGroup(course.getId(), 10);
        ClassGroup group2 = givenClassGroup(course.getId(), 10);
        group2.setClassName("排课筛选班2");
        group2.setTeacherId(7777L);
        classGroupMapper.updateById(group2);

        LocalDate yesterday = LocalDate.now().minusDays(1);
        LocalDate twoDaysAgo = LocalDate.now().minusDays(2);
        LocalDate threeDaysAgo = LocalDate.now().minusDays(3);
        ScheduleLesson lesson1 = givenLesson(group1.getId(), yesterday, 1, TEACHER_ID);
        ScheduleLesson lesson2 = givenLesson(group2.getId(), twoDaysAgo, 1, 7777L);
        ScheduleLesson lesson3 = givenLesson(group1.getId(), threeDaysAgo, 2, TEACHER_ID);

        assertThat(idsOf(scheduleService.pageScheduleLessons(1, 20, null, null, null,
                null, group1.getId(), null, null, 1, null, null)))
                .containsExactly(lesson1.getId());
        assertThat(idsOf(scheduleService.pageScheduleLessons(1, 20, null, null, null,
                null, null, 7777L, null, null, null, null)))
                .containsExactly(lesson2.getId());
        assertThat(idsOf(scheduleService.pageScheduleLessons(1, 20, null, null, null,
                null, null, null, null, null, twoDaysAgo, twoDaysAgo)))
                .containsExactly(lesson2.getId());
        assertThat(idsOf(scheduleService.pageScheduleLessons(1, 20, null, null, null,
                null, null, null, null, 2, null, null)))
                .containsExactly(lesson3.getId());
        assertThat(idsOf(scheduleService.pageScheduleLessons(1, 20, null, null, null,
                null, null, null, null, null, twoDaysAgo, yesterday)))
                .containsExactlyInAnyOrder(lesson1.getId(), lesson2.getId());
    }

    // ==================== 辅助 ====================

    private TeacherSalary givenSalary(Long teacherId, String month, int status) {
        TeacherSalary salary = new TeacherSalary();
        salary.setTeacherId(teacherId);
        salary.setSalaryMonth(month);
        salary.setLessonCount(BigDecimal.ONE);
        salary.setSubstituteCount(BigDecimal.ZERO);
        salary.setBaseAmount(new BigDecimal("100.00"));
        salary.setSubstituteAmount(BigDecimal.ZERO);
        salary.setBonusAmount(BigDecimal.ZERO);
        salary.setTotalAmount(new BigDecimal("100.00"));
        salary.setStatus(status);
        salary.setCalcSnapshotTime(LocalDateTime.now());
        teacherSalaryMapper.insert(salary);
        return salary;
    }

    private ExamSignup givenSignup(Long examId, Long studentId) {
        ExamSignup signup = new ExamSignup();
        signup.setExamId(examId);
        signup.setStudentId(studentId);
        signup.setStatus(1);
        examSignupMapper.insert(signup);
        return signup;
    }

    private ScheduleLesson givenLesson(Long classId, LocalDate date, int status, Long teacherId) {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setClassId(classId);
        lesson.setTeacherId(teacherId);
        lesson.setClassroomId(1L);
        lesson.setLessonDate(date);
        lesson.setStartTime(LocalTime.of(10, 0));
        lesson.setEndTime(LocalTime.of(11, 0));
        lesson.setStatus(status);
        scheduleLessonMapper.insert(lesson);
        return lesson;
    }

    private List<Long> idsOf(Page<ScheduleLesson> page) {
        return page.getRecords().stream().map(ScheduleLesson::getId).toList();
    }
}
