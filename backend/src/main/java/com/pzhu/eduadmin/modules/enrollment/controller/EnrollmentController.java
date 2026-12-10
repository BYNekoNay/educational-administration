package com.pzhu.eduadmin.modules.enrollment.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.enrollment.dto.ApproveAndPayRequest;
import com.pzhu.eduadmin.modules.enrollment.dto.EnrollmentContractRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.entity.EnrollmentContract;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentContractService;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentPaymentFacade;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu/enrollments")
@RequiredArgsConstructor
@RequirePermission({"menu:enrollment"})
public class EnrollmentController {

    private final EnrollmentService enrollmentService;
    private final EnrollmentPaymentFacade enrollmentPaymentFacade;
    private final ParentNotifyService parentNotifyService;
    private final EnrollmentContractService enrollmentContractService;

    @GetMapping
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<Enrollment>> list(PageQuery query,
                                               @RequestParam(required = false) Integer status) {
        return Result.success(PageResult.of(enrollmentService.page((int) query.getPageNum(), (int) query.getPageSize(),
                status, query.getSortField(), query.getSortOrder())));
    }

    @GetMapping("/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Enrollment> get(@PathVariable Long id) {
        Enrollment e = enrollmentService.getById(id);
        if (e == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        return Result.success(e);
    }

    /**
     * 通过并收款（一步式办理）。
     *
     * <p>由 {@link EnrollmentPaymentFacade} 在单事务内完成「审核通过 + 收款入账」：
     * 任一步失败整体回滚到待审核，不会留下 status=2 的半成品挂单。
     * status=3 时幂等返回最近一笔缴费（alreadyPaid=true）。</p>
     */
    @PostMapping("/{id}/approve-and-pay")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<java.util.Map<String, Object>> approveAndPay(
            @PathVariable Long id,
            @RequestBody(required = false) @Valid ApproveAndPayRequest request) {
        return Result.success(enrollmentPaymentFacade.approveAndPay(id, request));
    }

    @PostMapping
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Enrollment> create(@Valid @RequestBody Enrollment enrollment) {
        // 清除客户端不应设置的服务端控制字段
        enrollment.setId(null);
        enrollment.setAuditorId(null);
        enrollment.setAuditRemark(null);
        enrollment.setHoldExpireTime(null);
        enrollment.setIsDeleted(null);
        enrollment.setCreateTime(null);
        enrollment.setUpdateTime(null);
        LoginUser loginUser = CurrentUserHolder.get();
        if (enrollment.getParentUserId() == null) {
            enrollment.setParentUserId(loginUser.getUserId());
        }
        enrollment.setStatus(1); // 待审核
        return Result.success(enrollmentService.create(enrollment));
    }

    @PutMapping("/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Enrollment> update(@PathVariable Long id, @RequestBody Enrollment enrollment) {
        Enrollment existing = enrollmentService.getById(id);
        if (existing == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        // classId 变更保护
        if (enrollment.getClassId() != null && !enrollment.getClassId().equals(existing.getClassId())) {
            // 仅待审核(1)/待缴费(2)可变更班级；终态(>=3 已缴费/已拒绝/已失效/已退费)禁止，
            // 否则改班级会污染按班级归属的统计，且 null 状态直接拆箱会 NPE
            Integer st = existing.getStatus();
            if (st == null || st >= 3) {
                throw new BusinessException(409, "当前报名状态不可变更班级");
            }
            // 校验新班级归属于该课程
            enrollmentService.validateClassBelongsToCourse(enrollment.getClassId(), existing.getCourseId());
            // 变更班级时同样需要学员排课时间冲突检测（create 有此校验，update 不能绕过）
            enrollmentService.checkTimeConflict(existing.getStudentId(), enrollment.getClassId());
        }
        // 仅更新 classId，避免 updateById 将 stale 字段写回覆盖并发审核操作
        if (enrollment.getClassId() != null) {
            enrollmentService.updateClassId(id, enrollment.getClassId());
        }
        // 防止并发删除后 getById 返回 null
        Enrollment updated = enrollmentService.getById(id);
        if (updated == null) {
            throw new BusinessException(404, "报名记录不存在");
        }
        return Result.success(updated);
    }

    @DeleteMapping("/{id}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Void> delete(@PathVariable Long id) {
        enrollmentService.delete(id);
        return Result.success();
    }

    @PutMapping("/{id}/audit")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Enrollment> audit(@PathVariable Long id, @RequestParam Integer status, @RequestParam(required = false) String remark) {
        // 驳回（status=4）必须填写备注：与退费审核口径对齐，接口层强制（审计留痕）
        if (status != null && status == 4 && (remark == null || remark.trim().isEmpty())) {
            throw new BusinessException(400, "驳回时必须填写备注");
        }
        LoginUser loginUser = CurrentUserHolder.get();
        Enrollment audited = enrollmentService.audit(id, status, loginUser.getUserId(), remark);
        // 事务已提交（audit 为 @Transactional，返回即提交），通知家长；失败仅记日志不影响响应
        parentNotifyService.notifyEnrollmentAudit(audited);
        return Result.success(audited);
    }

    // ==================== 报名合同/协议归档 ====================

    @GetMapping("/{id}/contracts")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<java.util.List<EnrollmentContract>> listContracts(@PathVariable Long id) {
        return Result.success(enrollmentContractService.listByEnrollment(id));
    }

    @PostMapping("/{id}/contracts")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<EnrollmentContract> createContract(@PathVariable Long id,
                                                     @RequestBody EnrollmentContractRequest request) {
        LoginUser loginUser = CurrentUserHolder.get();
        return Result.success(enrollmentContractService.create(id, request, loginUser.getUserId()));
    }

    @PutMapping("/{id}/contracts/{contractId}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<EnrollmentContract> updateContract(@PathVariable Long id,
                                                     @PathVariable Long contractId,
                                                     @RequestBody EnrollmentContractRequest request) {
        return Result.success(enrollmentContractService.updateStatus(id, contractId, request));
    }

    @DeleteMapping("/{id}/contracts/{contractId}")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Void> deleteContract(@PathVariable Long id, @PathVariable Long contractId) {
        enrollmentContractService.delete(id, contractId);
        return Result.success();
    }
}
