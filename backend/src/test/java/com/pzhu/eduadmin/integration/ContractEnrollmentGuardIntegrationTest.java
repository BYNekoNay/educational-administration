package com.pzhu.eduadmin.integration;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.enrollment.dto.EnrollmentContractRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * INC-156：报名进入终态后合同链路必须收口。
 *
 * <p>此前可以给 4-已驳回 / 7-已撤回 的报名继续新建并签署合同，家长端「待签合同」列表照样出现，
 * 签完还会生成 PDF 和文件归属，最后留下一份「没有任何缴费记录却处于已签署」的合同，
 * 财务对账时既找不到收款依据，也无法解释这份合同的效力。</p>
 */
@DisplayName("集成测试：报名终态与电子合同收口")
class ContractEnrollmentGuardIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private EnrollmentContractService contractService;
    @Autowired
    private com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentContractMapper contractMapper;

    /** 一条真实课程+班级，用于构造可提交的报名。 */
    private Long[] courseAndClass(String tag) {
        com.pzhu.eduadmin.modules.course.entity.Course course =
                givenCourse("终态合同课程-" + tag + "-" + System.nanoTime(), 20, "2000.00");
        com.pzhu.eduadmin.modules.course.entity.ClassGroup classGroup = givenClassGroup(course.getId(), 10);
        return new Long[]{course.getId(), classGroup.getId()};
    }

    /** 直接落一条指定状态的报名（绕过状态机，构造历史/终态场景）。 */
    private Enrollment enrollmentWithStatus(int status) {
        Long[] cc = courseAndClass("直插" + status);
        Long studentId = givenStudent("终态合同学员-" + status + "-" + System.nanoTime());
        Enrollment enrollment = newEnrollment(studentId, cc[0], cc[1]);
        enrollment.setStatus(status);
        enrollmentMapper.insert(enrollment);
        return enrollment;
    }

    private EnrollmentContractRequest request() {
        EnrollmentContractRequest r = new EnrollmentContractRequest();
        r.setFileUrl("/api/files/contract-guard-test.pdf");
        r.setFileName("报名合同.pdf");
        r.setContractVersion("v1.0");
        return r;
    }

    @Test
    @DisplayName("已撤回(7)的报名不能再上传合同：409")
    void create_contractOnWithdrawnEnrollment_rejected() {
        Enrollment withdrawn = enrollmentWithStatus(7);

        assertThatThrownBy(() -> contractService.create(withdrawn.getId(), request(), AUDITOR_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能上传合同");
    }

    @Test
    @DisplayName("已退费(6)的报名不能再上传合同：409")
    void create_contractOnRefundedEnrollment_rejected() {
        Enrollment refunded = enrollmentWithStatus(6);

        assertThatThrownBy(() -> contractService.create(refunded.getId(), request(), AUDITOR_ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能上传合同");
    }

    @Test
    @DisplayName("待审核(1)的报名仍允许挂合同（不回归）")
    void create_contractOnPendingEnrollment_allowed() {
        Enrollment pending = enrollmentWithStatus(1);

        EnrollmentContract contract = contractService.create(pending.getId(), request(), AUDITOR_ID);

        assertThat(contract.getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("报名被驳回时，该报名下待签署合同自动终止，家长端不再出现待签任务")
    void audit_reject_terminatesPendingContracts() {
        Long studentId = givenStudent("驳回终止合同学员-" + System.nanoTime());
        Long[] cc = courseAndClass("驳回");
        Enrollment enrollment = newEnrollment(studentId, cc[0], cc[1]);
        Enrollment created = enrollmentService.create(enrollment);
        EnrollmentContract contract = contractService.create(created.getId(), request(), AUDITOR_ID);
        assertThat(contract.getStatus()).isEqualTo(1);

        enrollmentService.audit(created.getId(), 4, AUDITOR_ID, "资质不符，驳回");

        List<EnrollmentContract> after = contractService.listByEnrollment(created.getId());
        assertThat(after).hasSize(1);
        assertThat(after.get(0).getStatus()).isEqualTo(4); // 4-已终止
    }

    @Test
    @DisplayName("家长撤回报名时，待签署合同同样终止")
    void withdraw_terminatesPendingContracts() {
        Long studentId = givenStudent("撤回终止合同学员-" + System.nanoTime());
        com.pzhu.eduadmin.modules.student.entity.ParentStudent ps =
                new com.pzhu.eduadmin.modules.student.entity.ParentStudent();
        ps.setStudentId(studentId);
        ps.setParentUserId(PARENT_ID);
        ps.setRelation("家长");
        parentStudentMapper.insert(ps);
        Long[] cc = courseAndClass("流程");
        Enrollment created = enrollmentService.create(newEnrollment(studentId, cc[0], cc[1]));
        contractService.create(created.getId(), request(), AUDITOR_ID);

        enrollmentService.withdrawEnrollment(created.getId(), created.getParentUserId());

        assertThat(contractService.listByEnrollment(created.getId()))
                .allSatisfy(c -> assertThat(c.getStatus()).isEqualTo(4));
    }

    @Test
    @DisplayName("已签署(2)的合同不被驳回动作悄悄终止，仍由退费链路处理")
    void audit_reject_keepsSignedContractUntouched() {
        Long studentId = givenStudent("已签署保留学员-" + System.nanoTime());
        Long[] cc = courseAndClass("流程");
        Enrollment created = enrollmentService.create(newEnrollment(studentId, cc[0], cc[1]));
        EnrollmentContract contract = contractService.create(created.getId(), request(), AUDITOR_ID);
        // 手工推进到已签署：直接改库，避免依赖家长签署的完整链路
        EnrollmentContract patch = new EnrollmentContract();
        patch.setId(contract.getId());
        patch.setStatus(2);
        contractMapper.updateById(patch);

        enrollmentService.audit(created.getId(), 4, AUDITOR_ID, "驳回");

        List<EnrollmentContract> after = contractService.listByEnrollment(created.getId());
        assertThat(after).hasSize(1);
        assertThat(after.get(0).getStatus()).isEqualTo(2);
    }
}

