package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.service.CourseService;
import com.pzhu.eduadmin.modules.enrollment.controller.ParentController;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.finance.controller.FinanceController;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.learning.controller.ClassMomentController;
import com.pzhu.eduadmin.modules.learning.controller.GrowthReportController;
import com.pzhu.eduadmin.modules.learning.controller.LearningController;
import com.pzhu.eduadmin.modules.learning.dto.GrowthReportBatchGenerateRequest;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.mapper.ClassMomentMapper;
import com.pzhu.eduadmin.modules.learning.mapper.HomeworkMapper;
import com.pzhu.eduadmin.modules.learning.mapper.StudentGrowthReportMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.student.controller.StudentController;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P2 后端集成测试（真实 Spring 上下文 + H2）：
 * 班级筛选、报名/缴费/退费筛选、学员出勤趋势、移动端分页接口（PageResult + 第二页）。
 */
@DisplayName("P2 后端增强集成测试")
class P2BackendEnhancementIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private CourseService courseService;
    @Autowired
    private FinanceService financeService;
    @Autowired
    private EnrollmentService p2EnrollmentService;

    @Autowired
    private StudentController studentController;
    @Autowired
    private ClassMomentController classMomentController;
    @Autowired
    private GrowthReportController growthReportController;
    @Autowired
    private LearningController learningController;
    @Autowired
    private ParentController parentController;
    @Autowired
    private FinanceController financeController;

    @Autowired
    private ClassMomentMapper classMomentMapper;
    @Autowired
    private StudentGrowthReportMapper growthReportMapper;
    @Autowired
    private HomeworkMapper homeworkMapper;
    @Autowired
    private EnrollmentContractMapper enrollmentContractMapper;

    // ==================== 1. 班级列表筛选 ====================

    @Test
    @DisplayName("班级列表：keyword/courseId/teacherId/status 筛选均生效")
    void classListSupportsFilters() {
        Course course1 = givenCourse("班级筛选课程1", 10, "1000.00");
        Course course2 = givenCourse("班级筛选课程2", 10, "1000.00");
        ClassGroup c1 = givenClassGroup(course1.getId(), 10);
        c1.setClassName("钢琴小班A");
        c1.setTeacherId(TEACHER_ID);
        c1.setStatus(1);
        classGroupMapper.updateById(c1);
        ClassGroup c2 = givenClassGroup(course2.getId(), 10);
        c2.setClassName("古筝小班B");
        c2.setTeacherId(7777L);
        c2.setStatus(1);
        classGroupMapper.updateById(c2);
        ClassGroup c3 = givenClassGroup(course1.getId(), 10);
        c3.setClassName("钢琴小班C");
        c3.setTeacherId(TEACHER_ID);
        c3.setStatus(0);
        classGroupMapper.updateById(c3);

        assertThat(idsOf(courseService.pageClassGroups(1, 20, null, course1.getId(), null, null)))
                .containsExactlyInAnyOrder(c1.getId(), c3.getId());
        assertThat(idsOf(courseService.pageClassGroups(1, 20, null, null, TEACHER_ID, null)))
                .containsExactlyInAnyOrder(c1.getId(), c3.getId());
        assertThat(idsOf(courseService.pageClassGroups(1, 20, null, null, null, 1)))
                .containsExactlyInAnyOrder(c1.getId(), c2.getId());
        assertThat(idsOf(courseService.pageClassGroups(1, 20, "钢琴", null, null, null)))
                .containsExactlyInAnyOrder(c1.getId(), c3.getId());
        assertThat(idsOf(courseService.pageClassGroups(1, 20, null, course2.getId(), 7777L, 1)))
                .containsExactly(c2.getId());
    }

    // ==================== 2. 报名列表筛选 ====================

    @Test
    @DisplayName("报名列表：keyword/courseId/classId/dateFrom/dateTo 与 status 组合筛选生效")
    void enrollmentListSupportsFilters() {
        Course course1 = givenCourse("报名筛选课程1", 10, "1000.00");
        Course course2 = givenCourse("报名筛选课程2", 10, "1000.00");
        ClassGroup group1 = givenClassGroup(course1.getId(), 10);
        ClassGroup group2 = givenClassGroup(course2.getId(), 10);
        Long studentA = givenStudent("报名筛选张三");
        Long studentB = givenStudent("报名筛选李四");

        Enrollment e1 = insertEnrollment(studentA, course1.getId(), group1.getId(), 1,
                LocalDateTime.of(2026, 1, 10, 10, 0));
        Enrollment e2 = insertEnrollment(studentB, course1.getId(), group1.getId(), 2,
                LocalDateTime.of(2026, 2, 10, 10, 0));
        Enrollment e3 = insertEnrollment(studentA, course2.getId(), group2.getId(), 1,
                LocalDateTime.of(2026, 3, 10, 10, 0));

        assertThat(enrollmentIds(p2EnrollmentService.page(1, 20, 1, null, null,
                null, null, null, null, null)))
                .containsExactlyInAnyOrder(e1.getId(), e3.getId());
        assertThat(enrollmentIds(p2EnrollmentService.page(1, 20, null, null, null,
                null, course1.getId(), null, null, null)))
                .containsExactlyInAnyOrder(e1.getId(), e2.getId());
        assertThat(enrollmentIds(p2EnrollmentService.page(1, 20, null, null, null,
                null, null, group1.getId(), null, null)))
                .containsExactlyInAnyOrder(e1.getId(), e2.getId());
        assertThat(enrollmentIds(p2EnrollmentService.page(1, 20, null, null, null,
                "张三", null, null, null, null)))
                .containsExactlyInAnyOrder(e1.getId(), e3.getId());
        assertThat(enrollmentIds(p2EnrollmentService.page(1, 20, null, null, null,
                null, null, null, "2026-02-01", "2026-02-28")))
                .containsExactly(e2.getId());
    }

    @Test
    @DisplayName("报名列表：contractStatus 批量回填（最新合同优先/无合同 NONE/学员+课程回退）")
    void enrollmentListFillsContractStatus() {
        Course course1 = givenCourse("合同状态课程1", 10, "1000.00");
        Course course2 = givenCourse("合同状态课程2", 10, "1000.00");
        Long studentA = givenStudent("合同学员A");
        Long studentB = givenStudent("合同学员B");
        Long studentC = givenStudent("合同学员C");

        Enrollment e1 = insertEnrollment(studentA, course1.getId(), null, 3, LocalDateTime.now());
        Enrollment e2 = insertEnrollment(studentB, course1.getId(), null, 3, LocalDateTime.now());
        Enrollment e3 = insertEnrollment(studentC, course1.getId(), null, 1, LocalDateTime.now());
        Enrollment e4 = insertEnrollment(studentA, course2.getId(), null, 3, LocalDateTime.now());
        // e5 与 e4 同一学员同一课程且无直接合同，应回退关联到 e4 的合同
        Enrollment e5 = insertEnrollment(studentA, course2.getId(), null, 1, LocalDateTime.now());

        insertContract(e1.getId(), studentA, 2);   // 已签署
        insertContract(e2.getId(), studentB, 1);   // 待签署（旧）
        insertContract(e2.getId(), studentB, 4);   // 已终止（最新，覆盖旧合同）
        insertContract(e4.getId(), studentA, 3);   // 已归档 => SIGNED

        Page<Enrollment> page = p2EnrollmentService.page(1, 50, null, null, null,
                null, null, null, null, null);
        Map<Long, String> statuses = page.getRecords().stream()
                .collect(Collectors.toMap(Enrollment::getId, Enrollment::getContractStatus));

        assertThat(statuses)
                .containsEntry(e1.getId(), "SIGNED")
                .containsEntry(e2.getId(), "TERMINATED")
                .containsEntry(e3.getId(), "NONE")
                .containsEntry(e4.getId(), "SIGNED")
                .containsEntry(e5.getId(), "SIGNED");
    }

    // ==================== 3. 缴费 / 退费筛选 ====================

    @Test
    @DisplayName("缴费列表：startDate/endDate（含边界）与 payType 筛选生效")
    void paymentListSupportsDateRangeAndPayType() {
        Long studentId = givenStudent("缴费筛选学员");
        Course course = givenCourse("缴费筛选课程", 10, "1000.00");
        PaymentRecord p1 = insertPayment(studentId, course.getId(), 1, LocalDateTime.of(2026, 1, 10, 9, 0));
        PaymentRecord p2 = insertPayment(studentId, course.getId(), 2, LocalDateTime.of(2026, 1, 31, 23, 30));
        PaymentRecord p3 = insertPayment(studentId, course.getId(), 2, LocalDateTime.of(2026, 2, 15, 9, 0));

        assertThat(paymentIds(financeService.pagePaymentRecords(1, 20, null, null, null,
                "2026-01-01", "2026-01-31", null)))
                .containsExactlyInAnyOrder(p1.getId(), p2.getId());
        assertThat(paymentIds(financeService.pagePaymentRecords(1, 20, null, null, null,
                null, null, 2)))
                .containsExactlyInAnyOrder(p2.getId(), p3.getId());
        assertThat(paymentIds(financeService.pagePaymentRecords(1, 20, null, null, null,
                "2026-01-01", "2026-01-31", 2)))
                .containsExactly(p2.getId());
    }

    @Test
    @DisplayName("退费列表：startDate/endDate（含边界）与 status 筛选生效")
    void refundListSupportsDateRangeAndStatus() {
        Long studentId = givenStudent("退费筛选学员");
        RefundRecord r1 = insertRefund(studentId, 100L, 2, LocalDateTime.of(2026, 1, 5, 10, 0));
        RefundRecord r2 = insertRefund(studentId, 200L, 2, LocalDateTime.of(2026, 2, 5, 10, 0));
        RefundRecord r3 = insertRefund(studentId, 300L, 3, LocalDateTime.of(2026, 1, 25, 10, 0));

        assertThat(refundIds(financeService.pageRefundRecords(1, 20, null, null, null, null,
                "2026-01-01", "2026-01-31")))
                .containsExactlyInAnyOrder(r1.getId(), r3.getId());
        assertThat(refundIds(financeService.pageRefundRecords(1, 20, null, null, null, 2,
                null, null)))
                .containsExactlyInAnyOrder(r1.getId(), r2.getId());
        assertThat(refundIds(financeService.pageRefundRecords(1, 20, null, null, null, 2,
                "2026-01-01", "2026-01-31")))
                .containsExactly(r1.getId());
    }

    // ==================== 4. 学员出勤趋势 ====================

    @Test
    @DisplayName("学员出勤趋势：按月聚合 total/present/rate，无数据月份补零")
    void attendanceTrendAggregatesByMonth() {
        Long studentId = givenStudent("出勤趋势学员");
        Course course = givenCourse("出勤趋势课程", 10, "1000.00");
        ClassGroup group = givenClassGroup(course.getId(), 10);
        LocalDate today = LocalDate.now();
        LocalDate lastMonthDay = YearMonth.now().minusMonths(1).atDay(15);
        ScheduleLesson currentLesson = insertLesson(group.getId(), today);
        ScheduleLesson lastLesson = insertLesson(group.getId(), lastMonthDay);

        Attendance present = new Attendance();
        present.setLessonId(currentLesson.getId());
        present.setStudentId(studentId);
        present.setStatus(1);
        present.setCheckTime(today.atTime(10, 0));
        attendanceMapper.insert(present);

        Attendance absent = new Attendance();
        absent.setLessonId(lastLesson.getId());
        absent.setStudentId(studentId);
        absent.setStatus(4);
        absent.setCheckTime(lastMonthDay.atTime(10, 0));
        attendanceMapper.insert(absent);

        List<java.util.Map<String, Object>> trend = studentController.attendanceTrend(studentId, 6).getData();
        assertThat(trend).hasSize(6);
        java.util.Map<String, Object> last = trend.get(trend.size() - 1);
        assertThat(last.get("month")).isEqualTo(YearMonth.now().toString());
        assertThat(last.get("total")).isEqualTo(1);
        assertThat(last.get("present")).isEqualTo(1);
        assertThat(((Number) last.get("rate")).doubleValue()).isEqualTo(1.0);

        java.util.Map<String, Object> previous = trend.get(trend.size() - 2);
        assertThat(previous.get("month")).isEqualTo(YearMonth.now().minusMonths(1).toString());
        assertThat(previous.get("total")).isEqualTo(1);
        assertThat(previous.get("present")).isEqualTo(0);
        assertThat(((Number) previous.get("rate")).doubleValue()).isEqualTo(0.0);
    }

    // ==================== 5. 移动端分页接口 ====================

    @Test
    @DisplayName("家长端分页：课堂瞬间/成长报告/作业/缴费/课时流水均返回 PageResult 且第二页可翻")
    void parentPaginationEndpoints() {
        loginAs("PARENT");
        Long parentUserId = AUDITOR_ID;
        Long studentId = givenStudent("分页学员");
        Course course = givenCourse("家长分页课程", 10, "1000.00");
        ClassGroup group = givenClassGroup(course.getId(), 10);
        givenClassStudent(group.getId(), studentId, 1);
        ScheduleLesson lesson = insertLesson(group.getId(), LocalDate.now().minusDays(3));

        ParentStudent binding = new ParentStudent();
        binding.setParentUserId(parentUserId);
        binding.setStudentId(studentId);
        binding.setRelation("父亲");
        parentStudentMapper.insert(binding);

        // 课堂瞬间 5 条
        for (int i = 0; i < 5; i++) {
            ClassMoment moment = new ClassMoment();
            moment.setClassId(group.getId());
            moment.setTeacherId(TEACHER_ID);
            moment.setContent("瞬间" + i);
            moment.setStatus(1);
            moment.setCreateTime(LocalDateTime.now().minusMinutes(10 - i));
            classMomentMapper.insert(moment);
        }
        PageResult<ClassMoment> moments1 = classMomentController.childMoments(studentId, page(1, 2)).getData();
        PageResult<ClassMoment> moments2 = classMomentController.childMoments(studentId, page(2, 2)).getData();
        assertThat(moments1.getTotal()).isEqualTo(5);
        assertThat(moments1.getRecords()).hasSize(2);
        assertThat(moments2.getRecords()).hasSize(2);
        assertThat(moments2.getRecords().get(0).getId()).isNotEqualTo(moments1.getRecords().get(0).getId());

        // 成长报告 5 条（已发布，按周期倒序）
        for (int i = 0; i < 5; i++) {
            StudentGrowthReport report = new StudentGrowthReport();
            report.setStudentId(studentId);
            report.setPeriodType(1);
            YearMonth month = YearMonth.now().minusMonths(i);
            report.setPeriodStart(month.atDay(1));
            report.setPeriodEnd(month.atEndOfMonth());
            report.setStatus(2);
            report.setVersion(1);
            growthReportMapper.insert(report);
        }
        PageResult<StudentGrowthReport> reports1 = growthReportController.childReports(studentId, page(1, 2)).getData();
        PageResult<StudentGrowthReport> reports2 = growthReportController.childReports(studentId, page(2, 2)).getData();
        assertThat(reports1.getTotal()).isEqualTo(5);
        assertThat(reports1.getRecords()).hasSize(2);
        assertThat(reports2.getRecords()).hasSize(2);
        assertThat(reports1.getRecords().get(0).getPeriodStart())
                .isAfterOrEqualTo(reports1.getRecords().get(1).getPeriodStart());
        assertThat(reports2.getRecords().get(0).getId()).isNotEqualTo(reports1.getRecords().get(0).getId());

        // 作业 5 条（按创建时间倒序）
        for (int i = 0; i < 5; i++) {
            Homework homework = new Homework();
            homework.setLessonId(lesson.getId());
            homework.setTeacherId(TEACHER_ID);
            homework.setContent("作业" + i);
            homework.setCreateTime(LocalDateTime.now().minusMinutes(10 - i));
            homeworkMapper.insert(homework);
        }
        PageResult<Homework> homeworks1 = learningController.childHomeworks(null, studentId, page(1, 2)).getData();
        PageResult<Homework> homeworks2 = learningController.childHomeworks(null, studentId, page(2, 2)).getData();
        assertThat(homeworks1.getTotal()).isEqualTo(5);
        assertThat(homeworks1.getRecords()).hasSize(2);
        assertThat(homeworks2.getRecords()).hasSize(2);

        // 缴费 5 条
        for (int i = 0; i < 5; i++) {
            insertPayment(studentId, course.getId(), 2, LocalDateTime.now().minusMinutes(10 - i));
        }
        PageResult<PaymentRecord> payments1 = parentController.listPayments(page(1, 2), studentId).getData();
        PageResult<PaymentRecord> payments2 = parentController.listPayments(page(2, 2), studentId).getData();
        assertThat(payments1.getTotal()).isEqualTo(5);
        assertThat(payments1.getRecords()).hasSize(2);
        assertThat(payments2.getRecords()).hasSize(2);
        assertThat(payments2.getRecords().get(0).getId()).isNotEqualTo(payments1.getRecords().get(0).getId());

        // 课时流水 5 条
        for (int i = 0; i < 5; i++) {
            LessonFlow flow = new LessonFlow();
            flow.setAccountId(1L);
            flow.setStudentId(studentId);
            flow.setSourceType(1);
            flow.setChangeAmount(BigDecimal.ONE);
            flow.setChangeType(1);
            flow.setBeforeBalance(BigDecimal.TEN);
            flow.setAfterBalance(new BigDecimal("11"));
            flow.setRemark("流水" + i);
            flow.setCreateTime(LocalDateTime.now().minusMinutes(10 - i));
            lessonFlowMapper.insert(flow);
        }
        PageResult<LessonFlow> flows1 = financeController.childFlowsByStudentId(studentId, page(1, 2)).getData();
        PageResult<LessonFlow> flows2 = financeController.childFlowsByStudentId(studentId, page(2, 2)).getData();
        assertThat(flows1.getTotal()).isEqualTo(5);
        assertThat(flows1.getRecords()).hasSize(2);
        assertThat(flows2.getRecords()).hasSize(2);
        assertThat(flows2.getRecords().get(0).getId()).isNotEqualTo(flows1.getRecords().get(0).getId());
    }

    // ==================== 6. 成长报告批量生成 ====================

    @Test
    @DisplayName("成长报告批量生成：逐条复用单条逻辑，模板写入总评，单条失败不影响其他")
    void growthReportBatchGenerate() {
        loginAs("EDU_ADMIN");
        Long studentId = givenStudent("批量报告学员");
        GrowthReportBatchGenerateRequest request = new GrowthReportBatchGenerateRequest();
        request.setStudentIds(List.of(studentId, 999999L));
        request.setTemplate("本周期表现稳定，继续保持");
        // 不传 periodType，默认按月度生成
        request.setPeriodStart(LocalDate.now().minusMonths(1));
        request.setPeriodEnd(LocalDate.now());

        BatchResult result = growthReportController.batchGenerate(request).getData();

        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailCount()).isEqualTo(1);
        assertThat(result.getFailures()).hasSize(1);
        assertThat(result.getFailures().get(0).getId()).isEqualTo(999999L);

        List<StudentGrowthReport> reports = growthReportMapper.selectList(
                new LambdaQueryWrapper<StudentGrowthReport>()
                        .eq(StudentGrowthReport::getStudentId, studentId));
        assertThat(reports).hasSize(1);
        StudentGrowthReport report = reports.get(0);
        assertThat(report.getPeriodType()).isEqualTo(1);
        assertThat(report.getStatus()).isEqualTo(1);
        assertThat(report.getTeacherComment()).isEqualTo("本周期表现稳定，继续保持");
    }

    // ==================== 辅助 ====================

    private PageQuery page(int pageNum, int pageSize) {
        PageQuery query = new PageQuery();
        query.setPageNum(pageNum);
        query.setPageSize(pageSize);
        return query;
    }

    private EnrollmentContract insertContract(Long enrollmentId, Long studentId, int status) {
        EnrollmentContract contract = new EnrollmentContract();
        contract.setEnrollmentId(enrollmentId);
        contract.setStudentId(studentId);
        contract.setFileUrl("/api/files/contract-" + enrollmentId + ".pdf");
        contract.setFileName("报名合同.pdf");
        contract.setStatus(status);
        enrollmentContractMapper.insert(contract);
        return contract;
    }

    private Enrollment insertEnrollment(Long studentId, Long courseId, Long classId, int status,
                                        LocalDateTime createTime) {
        Enrollment enrollment = new Enrollment();
        enrollment.setStudentId(studentId);
        enrollment.setParentUserId(PARENT_ID);
        enrollment.setCourseId(courseId);
        enrollment.setClassId(classId);
        enrollment.setStatus(status);
        enrollment.setCreateTime(createTime);
        enrollmentMapper.insert(enrollment);
        return enrollment;
    }

    private PaymentRecord insertPayment(Long studentId, Long courseId, int payType, LocalDateTime payTime) {
        PaymentRecord payment = new PaymentRecord();
        payment.setEnrollmentId(1L);
        payment.setStudentId(studentId);
        payment.setCourseId(courseId);
        payment.setLessonCount(BigDecimal.ONE);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setPayType(payType);
        payment.setPayTime(payTime);
        payment.setOperatorId(AUDITOR_ID);
        payment.setOperatorRole("FINANCE");
        paymentRecordMapper.insert(payment);
        return payment;
    }

    private RefundRecord insertRefund(Long studentId, Long enrollmentId, int status, LocalDateTime createTime) {
        RefundRecord refund = new RefundRecord();
        refund.setStudentId(studentId);
        refund.setPaymentRecordId(1L);
        refund.setEnrollmentId(enrollmentId);
        refund.setApplicantId(AUDITOR_ID);
        refund.setApplicantRole("FINANCE");
        refund.setAmount(new BigDecimal("50.00"));
        refund.setLessonCount(BigDecimal.ONE);
        refund.setStatus(status);
        refund.setCreateTime(createTime);
        refundRecordMapper.insert(refund);
        return refund;
    }

    private ScheduleLesson insertLesson(Long classId, LocalDate date) {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setClassId(classId);
        lesson.setTeacherId(TEACHER_ID);
        lesson.setClassroomId(1L);
        lesson.setLessonDate(date);
        lesson.setStartTime(LocalTime.of(10, 0));
        lesson.setEndTime(LocalTime.of(11, 0));
        lesson.setStatus(2);
        scheduleLessonMapper.insert(lesson);
        return lesson;
    }

    private List<Long> idsOf(Page<ClassGroup> page) {
        return page.getRecords().stream().map(ClassGroup::getId).toList();
    }

    private List<Long> enrollmentIds(Page<Enrollment> page) {
        return page.getRecords().stream().map(Enrollment::getId).toList();
    }

    private List<Long> paymentIds(Page<PaymentRecord> page) {
        return page.getRecords().stream().map(PaymentRecord::getId).toList();
    }

    private List<Long> refundIds(Page<RefundRecord> page) {
        return page.getRecords().stream().map(RefundRecord::getId).toList();
    }
}
