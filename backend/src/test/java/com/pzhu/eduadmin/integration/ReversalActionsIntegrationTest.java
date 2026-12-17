package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.exam.mapper.ExamSignupMapper;
import com.pzhu.eduadmin.modules.exam.service.CertificateVerifyService;
import com.pzhu.eduadmin.modules.exam.service.ExamService;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.student.entity.MakeupLesson;
import com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper;
import com.pzhu.eduadmin.modules.student.service.MakeupService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.service.TeacherAdminService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 回正（作废/撤销）动作集成测试：真实 Spring 上下文 + H2。
 * 每个动作覆盖成功、非法状态、越权（服务层可判定的归属校验）三类。
 */
@DisplayName("回正动作集成测试")
class ReversalActionsIntegrationTest extends IntegrationTestSupport {

    @Autowired private LeaveRequestMapper leaveRequestMapper;
    @Autowired private LeaveRequestService leaveRequestService;
    @Autowired private LessonCompletionService lessonCompletionService;
    @Autowired private TeacherAdminService teacherAdminService;
    @Autowired private ExamSignupMapper examSignupMapper;
    @Autowired private ExamService examService;
    @Autowired private CertificateVerifyService certificateVerifyService;
    @Autowired private TeacherSalaryMapper teacherSalaryMapper;
    @Autowired private MakeupLessonMapper makeupLessonMapper;
    @Autowired private MakeupService makeupService;

    // ==================== A1 收费作废/冲正 ====================

    @Test
    @DisplayName("A1 作废收费：回冲课时、释放报名、写审计且重复调用幂等")
    void voidPaymentReversesLessonsAndIsIdempotent() {
        Long studentId = givenStudent("作废学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        PaymentRecord payment = givenPaidEnrollment(studentId, course, classGroup, 10, "1000");

        assertThat(accountOf(studentId, course.getId()).getRemainingLessons())
                .isEqualByComparingTo("10");

        loginAs("FINANCE");
        PaymentRecord voided = financeService.voidPayment(payment.getId(), AUDITOR_ID, "家长刷卡重复扣款");

        assertThat(voided.getStatus()).isEqualTo(2);
        assertThat(voided.getVoidReason()).contains("重复扣款");
        LessonAccount account = accountOf(studentId, course.getId());
        assertThat(account.getRemainingLessons()).isEqualByComparingTo("0");
        assertThat(account.getTotalLessons()).isEqualByComparingTo("0");
        List<LessonFlow> flows = flowsOf(account.getId());
        assertThat(flows).anyMatch(f -> f.getChangeType() == 2
                && f.getChangeAmount().compareTo(BigDecimal.ZERO) < 0
                && f.getRemark().contains("收费作废回冲"));
        assertThat(enrollmentMapper.selectById(payment.getEnrollmentId()).getStatus()).isEqualTo(6);
        assertThat(auditCount("作废收费")).isEqualTo(1);

        // 幂等：再次作废不报错、不重复回冲
        PaymentRecord again = financeService.voidPayment(payment.getId(), AUDITOR_ID, "再次作废");
        assertThat(again.getStatus()).isEqualTo(2);
        assertThat(flowsOf(account.getId())).hasSize(flows.size());
        assertThat(auditCount("作废收费")).isEqualTo(1);
    }

    @Test
    @DisplayName("V50：作废收费只认本学员本账户的真实缴费核销，不受撞号与调课核销干扰")
    void voidPaymentIgnoresCollidingOtherStudentAndManualAdjustSettlementFlows() {
        Long studentA = givenStudent("撞号学员A");
        Course courseA = givenCourse("钢琴A", 24, "2400");
        ClassGroup groupA = givenClassGroup(courseA.getId(), 10);
        PaymentRecord paymentA = givenPaidEnrollment(studentA, courseA, groupA, 10, "1000");

        Long studentB = givenStudent("撞号学员B");
        Course courseB = givenCourse("钢琴B", 24, "2400");
        ClassGroup groupB = givenClassGroup(courseB.getId(), 10);
        PaymentRecord paymentB = givenPaidEnrollment(studentB, courseB, groupB, 10, "1000");

        LessonAccount accountA = accountOf(studentA, courseA.getId());
        LessonAccount accountB = accountOf(studentB, courseB.getId());

        // 其他学员 A 的核销流水 source_id 撞上 paymentB.id
        LessonFlow foreign = new LessonFlow();
        foreign.setAccountId(accountA.getId());
        foreign.setStudentId(studentA);
        foreign.setSourceType(6);
        foreign.setSourceId(paymentB.getId());
        foreign.setChangeAmount(new BigDecimal("-3"));
        foreign.setChangeType(2);
        foreign.setBeforeBalance(new BigDecimal("10"));
        foreign.setAfterBalance(new BigDecimal("7"));
        foreign.setRemark("缴费自动核销历史欠费 3 课时");
        lessonFlowMapper.insert(foreign);

        // 同账户但属于人工调课加课触发的核销（source_id 记的是调课流水 id，同样撞号）
        LessonFlow manual = new LessonFlow();
        manual.setAccountId(accountB.getId());
        manual.setStudentId(studentB);
        manual.setSourceType(6);
        manual.setSourceId(paymentB.getId());
        manual.setChangeAmount(new BigDecimal("-2"));
        manual.setChangeType(2);
        manual.setBeforeBalance(new BigDecimal("10"));
        manual.setAfterBalance(new BigDecimal("8"));
        manual.setRemark("人工调整加课自动核销历史欠费 2 课时");
        lessonFlowMapper.insert(manual);

        loginAs("FINANCE");
        financeService.voidPayment(paymentB.getId(), AUDITOR_ID, "撞号核销验证");

        assertThat(accountOf(studentB, courseB.getId()).getRemainingLessons())
                .isEqualByComparingTo("0");
        assertThat(flowsOf(accountB.getId()))
                .noneMatch(f -> f.getRemark() != null && f.getRemark().contains("回冲欠费核销"));
        // 学员 A 的账户不受影响
        assertThat(accountOf(studentA, courseA.getId()).getRemainingLessons())
                .isEqualByComparingTo("10");
    }

    @Test
    @DisplayName("A1 存在有效退费时拒绝作废")
    void voidPaymentRejectedWhenActiveRefundExists() {
        Long studentId = givenStudent("退费中学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        PaymentRecord payment = givenPaidEnrollment(studentId, course, classGroup, 10, "1000");

        RefundRecord refund = new RefundRecord();
        refund.setStudentId(studentId);
        refund.setPaymentRecordId(payment.getId());
        refund.setEnrollmentId(payment.getEnrollmentId());
        refund.setApplicantId(PARENT_ID);
        refund.setApplicantRole("PARENT");
        refund.setAmount(new BigDecimal("500"));
        refund.setLessonCount(new BigDecimal("5"));
        refund.setStatus(1);
        refundRecordMapper.insert(refund);

        loginAs("FINANCE");
        assertThatThrownBy(() -> financeService.voidPayment(payment.getId(), AUDITOR_ID, "重复"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能作废");
        assertThat(paymentRecordMapper.selectById(payment.getId()).getStatus()).isEqualTo(1);
    }

    // ==================== A2 撤销请假审批 ====================

    @Test
    @DisplayName("A2 撤销请假审批（覆盖原出勤型）：考勤恢复为到课、扣回课时、写审计")
    void revokeLeaveApprovalRestoresAttendanceAndLessons() {
        Long studentId = givenStudent("请假学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        givenClassStudent(classGroup.getId(), studentId, 1);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        LessonAccount account = givenAccount(studentId, course.getId(), "11", 0);

        Attendance attendance = new Attendance();
        attendance.setLessonId(lesson.getId());
        attendance.setStudentId(studentId);
        attendance.setStatus(3);
        attendance.setDeductLessons(BigDecimal.ZERO);
        attendance.setRequiredLessons(new BigDecimal("1"));
        attendance.setArrearLessons(BigDecimal.ZERO);
        // V43 新口径：覆盖原出勤记录生成的请假考勤，撤销后恢复考勤行并扣回课时
        attendance.setRemark("请假审批覆盖原出勤记录");
        attendanceMapper.insert(attendance);

        LessonFlow refundFlow = new LessonFlow();
        refundFlow.setAccountId(account.getId());
        refundFlow.setStudentId(studentId);
        refundFlow.setLessonId(lesson.getId());
        refundFlow.setSourceType(3);
        refundFlow.setSourceId(attendance.getId());
        refundFlow.setChangeAmount(new BigDecimal("1"));
        refundFlow.setChangeType(1);
        refundFlow.setBeforeBalance(new BigDecimal("10"));
        refundFlow.setAfterBalance(new BigDecimal("11"));
        refundFlow.setRemark("请假审批回冲出勤扣减");
        lessonFlowMapper.insert(refundFlow);

        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, lesson.getLessonDate(), 2);

        loginAs("EDU_ADMIN");
        LeaveRequest revoked = leaveRequestService.revokeApproval(lr.getId(), AUDITOR_ID, "家长已销假");

        assertThat(revoked.getStatus()).isEqualTo(1);
        // 覆盖型撤销：考勤行恢复为到课（不再消失），账户扣回 1 节，避免重新点名二次扣课
        assertThat(attendanceCountOf(lesson.getId(), studentId)).isEqualTo(1);
        Attendance restored = attendanceMapper.selectOne(new LambdaQueryWrapper<Attendance>()
                .eq(Attendance::getLessonId, lesson.getId())
                .eq(Attendance::getStudentId, studentId));
        assertThat(restored.getStatus()).isEqualTo(1);
        assertThat(restored.getDeductLessons()).isEqualByComparingTo("1");
        LessonAccount latest = accountOf(studentId, course.getId());
        assertThat(latest.getRemainingLessons()).isEqualByComparingTo("10");
        assertThat(flowsOf(account.getId()))
                .anyMatch(f -> f.getChangeType() == 2
                        && f.getRemark().contains("撤销请假审批扣回课时"));
        assertThat(auditCount("撤销请假审批")).isEqualTo(1);
    }

    @Test
    @DisplayName("A2 撤销请假审批（自动创建型）：删除请假考勤且不扣课时")
    void revokeLeaveApprovalAutoCreatedDeletesAttendanceWithoutDeduct() {
        Long studentId = givenStudent("自动请假学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        givenClassStudent(classGroup.getId(), studentId, 1);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        givenAccount(studentId, course.getId(), "11", 0);

        Attendance attendance = new Attendance();
        attendance.setLessonId(lesson.getId());
        attendance.setStudentId(studentId);
        attendance.setStatus(3);
        attendance.setDeductLessons(BigDecimal.ZERO);
        attendance.setRemark("请假审批自动创建");
        attendanceMapper.insert(attendance);

        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, lesson.getLessonDate(), 2);
        loginAs("EDU_ADMIN");
        leaveRequestService.revokeApproval(lr.getId(), AUDITOR_ID, "家长已销假");

        assertThat(attendanceCountOf(lesson.getId(), studentId)).isZero();
        assertThat(accountOf(studentId, course.getId()).getRemainingLessons()).isEqualByComparingTo("11");
    }

    @Test
    @DisplayName("A2 非法状态：仅已通过的请假可撤销审批")
    void revokeLeaveApprovalRejectsIllegalStatus() {
        Long studentId = givenStudent("已拒绝学员");
        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, LocalDate.now().minusDays(1), 3);
        loginAs("EDU_ADMIN");
        assertThatThrownBy(() -> leaveRequestService.revokeApproval(lr.getId(), AUDITOR_ID, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已通过");
    }

    @Test
    @DisplayName("A2 越权：教师不能撤销非本人班级学员的请假审批")
    void teacherCannotRevokeForeignLeaveApproval() {
        Long studentId = givenStudent("他班学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        givenClassStudent(classGroup.getId(), studentId, 1);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, lesson.getLessonDate(), 2);

        assertThatThrownBy(() -> leaveRequestService.revokeApprovalByTeacher(lr.getId(), 888888L, "越权"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不属于您的班级");
    }

    // ==================== A3 撤销结课 ====================

    @Test
    @DisplayName("A3 撤销结课：已完成回到待上课并清结课时间")
    void revokeLessonCompletionClearsCompleteTime() {
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        lesson.setStatus(2);
        lesson.setCompleteTime(LocalDateTime.now());
        scheduleLessonMapper.updateById(lesson);

        loginAs("EDU_ADMIN");
        ScheduleLesson reverted = lessonCompletionService.revokeComplete(lesson.getId(), AUDITOR_ID, "错点结课");

        assertThat(reverted.getStatus()).isEqualTo(1);
        ScheduleLesson latest = scheduleLessonMapper.selectById(lesson.getId());
        assertThat(latest.getStatus()).isEqualTo(1);
        assertThat(latest.getCompleteTime()).isNull();
        assertThat(auditCount("撤销结课")).isEqualTo(1);

        // 幂等
        assertThat(lessonCompletionService.revokeComplete(lesson.getId(), AUDITOR_ID, "再次撤销").getStatus())
                .isEqualTo(1);
        assertThat(auditCount("撤销结课")).isEqualTo(1);
    }

    @Test
    @DisplayName("A3 薪资已确认时拒绝撤销结课")
    void revokeLessonCompletionRejectedWhenSalaryConfirmed() {
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        lesson.setStatus(2);
        lesson.setCompleteTime(LocalDateTime.now());
        scheduleLessonMapper.updateById(lesson);

        TeacherSalary salary = new TeacherSalary();
        salary.setTeacherId(TEACHER_ID);
        salary.setSalaryMonth(lesson.getLessonDate().format(DateTimeFormatter.ofPattern("yyyy-MM")));
        salary.setStatus(2);
        salary.setCalcSnapshotTime(LocalDateTime.now());
        teacherSalaryMapper.insert(salary);

        loginAs("EDU_ADMIN");
        assertThatThrownBy(() -> lessonCompletionService.revokeComplete(lesson.getId(), AUDITOR_ID, "改口径"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("薪资已确认");
        assertThat(scheduleLessonMapper.selectById(lesson.getId()).getStatus()).isEqualTo(2);
    }

    // ==================== A4 家长撤回请假 ====================

    private void givenParentBinding(Long studentId, Long parentId) {
        com.pzhu.eduadmin.modules.student.entity.ParentStudent ps =
                new com.pzhu.eduadmin.modules.student.entity.ParentStudent();
        ps.setStudentId(studentId);
        ps.setParentUserId(parentId);
        ps.setRelation("家长");
        parentStudentMapper.insert(ps);
    }

    @Test
    @DisplayName("A4 家长撤回待审批请假")
    void parentWithdrawPendingLeave() {
        Long studentId = givenStudent("撤回请假学员");
        givenParentBinding(studentId, PARENT_ID);
        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, LocalDate.now().plusDays(1), 1);
        loginAs("PARENT");
        LeaveRequest withdrawn = leaveRequestService.withdrawByParent(lr.getId(), PARENT_ID, "行程取消");
        assertThat(withdrawn.getStatus()).isEqualTo(4);
        assertThat(auditCount("家长撤回请假申请")).isEqualTo(1);

        // 幂等
        assertThat(leaveRequestService.withdrawByParent(lr.getId(), PARENT_ID, null).getStatus()).isEqualTo(4);
    }

    @Test
    @DisplayName("A4 非法状态：已通过的请假不可撤回")
    void parentCannotWithdrawApprovedLeave() {
        Long studentId = givenStudent("已通过学员");
        givenParentBinding(studentId, PARENT_ID);
        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, LocalDate.now().minusDays(1), 2);
        loginAs("PARENT");
        assertThatThrownBy(() -> leaveRequestService.withdrawByParent(lr.getId(), PARENT_ID, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅待审批");
    }

    @Test
    @DisplayName("A4 越权：家长不能撤回他人请假")
    void parentCannotWithdrawOthersLeave() {
        Long studentId = givenStudent("他人学员");
        LeaveRequest lr = givenLeaveRequest(studentId, PARENT_ID, LocalDate.now().plusDays(1), 1);
        loginAs("PARENT");
        assertThatThrownBy(() -> leaveRequestService.withdrawByParent(lr.getId(), 777777L, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权撤回");
    }

    // ==================== A5 家长撤回退费 ====================

    @Test
    @DisplayName("A5 家长撤回待审核退费")
    void parentWithdrawPendingRefund() {
        Long studentId = givenStudent("退费学员");
        givenParentBinding(studentId, PARENT_ID);
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        PaymentRecord payment = givenPaidEnrollment(studentId, course, classGroup, 10, "1000");
        RefundRecord refund = givenRefund(studentId, payment, PARENT_ID, 1);

        loginAs("PARENT");
        RefundRecord withdrawn = financeService.withdrawRefund(refund.getId(), PARENT_ID, "暂不退费");
        assertThat(withdrawn.getStatus()).isEqualTo(4);
        assertThat(auditCount("家长撤回退费申请")).isEqualTo(1);
        assertThat(financeService.withdrawRefund(refund.getId(), PARENT_ID, null).getStatus()).isEqualTo(4);
    }

    @Test
    @DisplayName("A5 非法状态：已通过的退费不可撤回")
    void parentCannotWithdrawApprovedRefund() {
        Long studentId = givenStudent("已通过退费学员");
        givenParentBinding(studentId, PARENT_ID);
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        PaymentRecord payment = givenPaidEnrollment(studentId, course, classGroup, 10, "1000");
        RefundRecord refund = givenRefund(studentId, payment, PARENT_ID, 2);

        loginAs("PARENT");
        assertThatThrownBy(() -> financeService.withdrawRefund(refund.getId(), PARENT_ID, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅待审核");
    }

    @Test
    @DisplayName("A5 越权：家长不能撤回他人退费")
    void parentCannotWithdrawOthersRefund() {
        Long studentId = givenStudent("他人退费学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        PaymentRecord payment = givenPaidEnrollment(studentId, course, classGroup, 10, "1000");
        RefundRecord refund = givenRefund(studentId, payment, PARENT_ID, 1);

        loginAs("PARENT");
        assertThatThrownBy(() -> financeService.withdrawRefund(refund.getId(), 777777L, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权撤回");
    }

    // ==================== A8 撤销教师离职 ====================

    @Test
    @DisplayName("A8 撤销离职：恢复在职、清离职日、token 版本递增")
    void restoreResignationClearsLeaveDateAndBumpsVersion() {
        Long teacherId = givenTeacher(0, LocalDate.now().minusDays(10));
        loginAs("SUPER_ADMIN");
        teacherAdminService.restoreResignation(teacherId, "离职撤回，继续任教");

        User teacher = userMapper.selectById(teacherId);
        assertThat(teacher.getStatus()).isEqualTo(1);
        assertThat(teacher.getLeaveDate()).isNull();
        assertThat(teacher.getVersion()).isEqualTo(1);
        assertThat(auditCount("撤销离职")).isEqualTo(1);
    }

    @Test
    @DisplayName("A8 非法状态：在职教师无需撤销离职")
    void restoreResignationRejectsActiveTeacher() {
        Long teacherId = givenTeacher(1, null);
        loginAs("SUPER_ADMIN");
        assertThatThrownBy(() -> teacherAdminService.restoreResignation(teacherId, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无需撤销离职");
    }

    // ==================== A9 撤销发证 ====================

    @Test
    @DisplayName("A9 撤销发证：证书失效且公开校验返回无效")
    void revokeCertificateMakesVerificationInvalid() {
        Long studentId = givenStudent("考级学员");
        ExamSignup signup = givenIssuedSignup(studentId, "CERT-2026-001");

        loginAs("EDU_ADMIN");
        ExamSignup revoked = examService.revokeCertificate(signup.getId(), "证书信息有误");

        assertThat(revoked.getStatus()).isEqualTo(2);
        assertThat(revoked.getCertificateStatus()).isEqualTo(2);
        assertThat(certificateVerifyService.verify("CERT-2026-001").isValid()).isFalse();
        assertThat(auditCount("撤销发证")).isEqualTo(1);

        // 幂等
        assertThat(examService.revokeCertificate(signup.getId(), "再次撤销").getCertificateStatus())
                .isEqualTo(2);
        assertThat(auditCount("撤销发证")).isEqualTo(1);
    }

    @Test
    @DisplayName("A9 撤销发证：带真实证书文件 + 长原因仍可撤销（operation_log.operation ≤ 100）")
    void revokeCertificateWithFileUrlAndLongReasonSucceeds() {
        Long studentId = givenStudent("证书文件学员");
        ExamSignup signup = new ExamSignup();
        signup.setExamId(1L);
        signup.setStudentId(studentId);
        signup.setStatus(3);
        signup.setCertificateNo("CERT-2026-FILE-001");
        signup.setCertificateFileUrl("/api/files/54d8121319a74612b7d6aa642c0db9a3.pdf");
        signup.setCertificateStatus(1);
        signup.setCertificateIssuedAt(LocalDateTime.now());
        examSignupMapper.insert(signup);

        loginAs("EDU_ADMIN");
        // 控制器允许原因最长 200 字；operation_log.operation 只有 VARCHAR(100)，
        // 原实现拼上文件地址后必超长 → Data too long → 撤销事务整体回滚（V41 线上实测）
        String longReason = "证书信息有误，需要重新制作并换发新证，".repeat(6);
        ExamSignup revoked = examService.revokeCertificate(signup.getId(), longReason);

        assertThat(revoked.getCertificateStatus()).isEqualTo(2);
        assertThat(revoked.getCertificateFileUrl()).isNull();
        assertThat(auditCount("撤销发证")).isEqualTo(1);
        String operation = jdbcTemplate.queryForObject(
                "SELECT operation FROM operation_log WHERE operation LIKE '%撤销发证%' ORDER BY id DESC LIMIT 1",
                String.class);
        assertThat(operation).isNotNull();
        assertThat(operation.length()).isLessThanOrEqualTo(100);
    }

    @Test
    @DisplayName("A9 非法状态：未发证记录不可撤销")
    void revokeCertificateRejectsNotIssued() {
        Long studentId = givenStudent("未发证学员");
        ExamSignup signup = givenIssuedSignup(studentId, null);
        loginAs("EDU_ADMIN");
        assertThatThrownBy(() -> examService.revokeCertificate(signup.getId(), "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已发证");
    }

    // ==================== A10 撤销补课完成 ====================

    @Test
    @DisplayName("A10 撤销补课完成：回到待补课，不影响考勤与课时")
    void revokeMakeupCompletionKeepsAttendanceAndLessons() {
        Long studentId = givenStudent("补课学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        LessonAccount account = givenAccount(studentId, course.getId(), "10", 0);
        MakeupLesson makeup = givenMakeup(studentId, course.getId(), lesson.getId(), 1);

        loginAs("EDU_ADMIN");
        makeupService.revokeComplete(makeup.getId(), AUDITOR_ID, "补课未实际上课");

        MakeupLesson latest = makeupLessonMapper.selectById(makeup.getId());
        assertThat(latest.getStatus()).isZero();
        assertThat(latest.getCompletedAt()).isNull();
        assertThat(accountOf(studentId, course.getId()).getRemainingLessons())
                .isEqualByComparingTo("10");
        assertThat(auditCount("撤销补课完成")).isEqualTo(1);

        assertThat(makeupService.revokeComplete(makeup.getId(), AUDITOR_ID, "再次撤销").getStatus()).isZero();
    }

    @Test
    @DisplayName("A10 非法状态：已取消补课不可撤销完成")
    void revokeMakeupCompletionRejectsCancelled() {
        Long studentId = givenStudent("已取消补课学员");
        Course course = givenCourse("钢琴", 24, "2400");
        ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        ScheduleLesson lesson = givenLesson(classGroup.getId());
        MakeupLesson makeup = givenMakeup(studentId, course.getId(), lesson.getId(), 2);

        loginAs("EDU_ADMIN");
        assertThatThrownBy(() -> makeupService.revokeComplete(makeup.getId(), AUDITOR_ID, "x"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已完成");
    }

    // ==================== 夹具 ====================

    private LeaveRequest givenLeaveRequest(Long studentId, Long parentUserId, LocalDate date, int status) {
        LeaveRequest lr = new LeaveRequest();
        lr.setStudentId(studentId);
        lr.setParentUserId(parentUserId);
        lr.setLessonDate(date);
        lr.setReason("集成测试请假");
        lr.setStatus(status);
        leaveRequestMapper.insert(lr);
        return lr;
    }

    private RefundRecord givenRefund(Long studentId, PaymentRecord payment, Long applicantId, int status) {
        RefundRecord refund = new RefundRecord();
        refund.setStudentId(studentId);
        refund.setPaymentRecordId(payment.getId());
        refund.setEnrollmentId(payment.getEnrollmentId());
        refund.setApplicantId(applicantId);
        refund.setApplicantRole("PARENT");
        refund.setAmount(new BigDecimal("300"));
        refund.setLessonCount(new BigDecimal("3"));
        refund.setStatus(status);
        refundRecordMapper.insert(refund);
        return refund;
    }

    private Long givenTeacher(int status, LocalDate leaveDate) {
        User user = new User();
        user.setUsername("teacher-" + System.nanoTime());
        user.setPassword("integration-test-placeholder");
        user.setRealName("集成测试教师");
        user.setRoleCode("TEACHER");
        user.setStatus(status);
        user.setLeaveDate(leaveDate);
        user.setVersion(0);
        userMapper.insert(user);
        return user.getId();
    }

    private ExamSignup givenIssuedSignup(Long studentId, String certNo) {
        ExamSignup signup = new ExamSignup();
        signup.setExamId(1L);
        signup.setStudentId(studentId);
        signup.setStatus(certNo == null ? 1 : 3);
        signup.setCertificateNo(certNo);
        if (certNo != null) {
            signup.setCertificateIssuedAt(LocalDateTime.now());
            signup.setCertificateStatus(1);
        }
        examSignupMapper.insert(signup);
        return signup;
    }

    private MakeupLesson givenMakeup(Long studentId, Long courseId, Long targetLessonId, int status) {
        MakeupLesson makeup = new MakeupLesson();
        makeup.setLeaveRequestId(1L);
        makeup.setStudentId(studentId);
        makeup.setCourseId(courseId);
        makeup.setTargetScheduleId(targetLessonId);
        makeup.setStatus(status);
        if (status == 1) {
            makeup.setCompletedAt(LocalDateTime.now());
            makeup.setCompletedBy(AUDITOR_ID);
        }
        makeupLessonMapper.insert(makeup);
        return makeup;
    }

    private int auditCount(String keyword) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM operation_log WHERE operation LIKE ?",
                Integer.class, "%" + keyword + "%");
        return count == null ? 0 : count;
    }
}
