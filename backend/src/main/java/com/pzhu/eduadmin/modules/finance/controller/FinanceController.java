package com.pzhu.eduadmin.modules.finance.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.finance.entity.*;
import com.pzhu.eduadmin.modules.finance.dto.LessonAccountAdjustRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalResult;
import com.pzhu.eduadmin.modules.finance.dto.PaymentReceiptVO;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance")
@RequiredArgsConstructor
public class FinanceController {

    private final FinanceService financeService;
    private final ParentStudentMapper parentStudentMapper;
    private final StatisticsService statisticsService;
    private final ParentNotifyService parentNotifyService;

    // ---- 财务端 ----
    @GetMapping("/payments")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<PaymentRecord>> listPayments(PageQuery query,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) Integer payType) {
        return Result.success(PageResult.of(financeService.pagePaymentRecords((int) query.getPageNum(), (int) query.getPageSize(),
                query.getSortField(), query.getSortOrder(), query.getKeyword(), startDate, endDate, payType)));
    }

    @PostMapping("/payments")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:payment"})
    public Result<PaymentRecord> createPayment(@Valid @RequestBody PaymentRecord record) {
        // Mass assignment protection: strip server-controlled fields
        record.setId(null);
        record.setCreateTime(null);
        record.setUpdateTime(null);
        record.setVersion(null);
        record.setPromotionId(null);
        record.setOriginalAmount(null);
        record.setDiscountAmount(null);
        record.setBonusLessons(null);
        record.setUnitPrice(null);
        record.setOperatorId(CurrentUserHolder.get().getUserId());
        record.setOperatorRole("FINANCE");
        if (record.getPayTime() == null) {
            record.setPayTime(LocalDateTime.now());
        }
        PaymentRecord created = financeService.createPayment(record);
        // A4：财务登记缴费后通知学员绑定家长（服务为 @Transactional，返回即提交；失败仅记日志）
        parentNotifyService.notifyPaymentRecorded(created);
        return Result.success(created);
    }

    /** 收费作废/冲正：回冲课时并释放报名，原因必填；已作废重复调用幂等。 */
    @PostMapping("/payments/{id}/void")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:payment"})
    public Result<PaymentRecord> voidPayment(@PathVariable Long id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        Object reasonObj = body != null ? body.get("reason") : null;
        String reason = reasonObj != null ? reasonObj.toString().trim() : null;
        if (reason == null || reason.isEmpty()) {
            throw new BusinessException(400, "作废原因不能为空");
        }
        if (reason.length() > 200) {
            throw new BusinessException(400, "作废原因不能超过200字");
        }
        // INC-61：作废最后一笔有效缴费会连带把学员退班，属于不可轻易撤销的联动，
        // 必须由前端二次确认后显式传 confirmWithdraw=true。
        Object confirmObj = body != null ? body.get("confirmWithdraw") : null;
        boolean confirmWithdraw = confirmObj != null
                && ("true".equalsIgnoreCase(confirmObj.toString()) || Boolean.TRUE.equals(confirmObj));
        PaymentRecord voided = financeService.voidPayment(
                id, CurrentUserHolder.get().getUserId(), reason, confirmWithdraw);
        // A4：缴费作废后通知学员绑定家长（款项与课时已回冲，家长需知情；失败仅记日志）
        parentNotifyService.notifyPaymentVoided(voided);
        return Result.success(voided);
    }

    @GetMapping("/refunds")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})    public Result<PageResult<RefundRecord>> listRefunds(PageQuery query,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        return Result.success(PageResult.of(financeService.pageRefundRecords((int) query.getPageNum(), (int) query.getPageSize(),
                query.getSortField(), query.getSortOrder(), query.getKeyword(), status, startDate, endDate)));
    }

    @PostMapping("/refunds")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:refund"})
    public Result<RefundRecord> createRefund(@Valid @RequestBody RefundRecord record) {
        // 清除客户端不应设置的审核字段
        record.setId(null);
        record.setAuditorId(null);
        record.setCreateTime(null);
        record.setUpdateTime(null);
        record.setApplicantId(CurrentUserHolder.get().getUserId());
        record.setApplicantRole("FINANCE");
        record.setStatus(1);
        return Result.success(financeService.createRefund(record));
    }

    @PutMapping("/refunds/{id}/audit")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:refund"})
    public Result<RefundRecord> auditRefund(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object statusObj = body.get("status");
        if (statusObj == null) throw new BusinessException(400, "审核状态不能为空");
        Integer status;
        try {
            status = statusObj instanceof Integer ? (Integer) statusObj : Integer.parseInt(statusObj.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "审核状态格式不正确");
        }
        if (status != 2 && status != 3) {
            throw new BusinessException(400, "审核状态仅支持 2-通过 或 3-驳回");
        }
        BigDecimal refundAmount;
        try {
            Object ra = body.get("refundAmount");
            refundAmount = ra != null ? new BigDecimal(ra.toString()) : BigDecimal.ZERO;
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "退费金额格式不正确");
        }
        // V43：纯赠送课时报名可退金额为 0，允许显式传入 refundAmount=0 通过审核；
        // 但仍拒绝负数或未提供金额字段（防止把「漏填」当成 0 元退费）
        if (status == 2 && refundAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "退费金额不能为负数");
        }
        if (status == 2 && refundAmount.compareTo(BigDecimal.ZERO) == 0 && !body.containsKey("refundAmount")) {
            throw new BusinessException(400, "审核通过时必须指定退费金额（纯赠送课时退费可填 0）");
        }
        // 审核备注：驳回时必填（审计事件，接口层强制，不再依赖前端），通过时选填；统一截断到列宽 255
        String remark = body.get("remark") != null ? body.get("remark").toString().trim() : null;
        if (remark != null && remark.isEmpty()) remark = null;
        if (status == 3 && remark == null) {
            throw new BusinessException(400, "驳回时必须填写原因");
        }
        if (remark != null && remark.length() > 255) remark = remark.substring(0, 255);
        RefundRecord audited = financeService.auditRefund(id, status,
                CurrentUserHolder.get().getUserId(), refundAmount, remark);
        // 审核事务已提交（auditRefund 为 @Transactional，返回即 commit），通知学员绑定的家长；失败仅记日志
        parentNotifyService.notifyRefundAudit(audited);
        return Result.success(audited);
    }

    @GetMapping("/refunds/stats")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<Map<String, Object>> refundStats() {
        // 退费页顶部状态分布卡：4 个计数 + 通过金额合计（机构量级，直接全量统计即可）
        return Result.success(financeService.refundStats());
    }

    @GetMapping("/lesson-accounts/lookup")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<LessonAccount> lookupLessonAccount(@RequestParam Long studentId,
                                                     @RequestParam Long courseId) {
        // 字面路径优先于 /lesson-accounts/{id}，不会被 Long 转换命中。
        // 收费页「调整课时」入口需要按 学员+课程 定位账户（列表里只有学员名，没有 accountId）
        LessonAccount account = financeService.getAccountByStudentAndCourse(studentId, courseId);
        if (account == null) {
            throw new BusinessException(404, "该学员在此课程下没有课时账户");
        }
        return Result.success(account);
    }

    @GetMapping("/lesson-accounts")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<LessonAccount>> listLessonAccounts(PageQuery query,
            @RequestParam(required = false) Long studentId) {
        return Result.success(PageResult.of(financeService.pageLessonAccounts((int) query.getPageNum(), (int) query.getPageSize(),
                query.getSortField(), query.getSortOrder(), query.getKeyword(), studentId)));
    }

    @GetMapping("/lesson-accounts/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<LessonAccount> getLessonAccount(@PathVariable Long id) {
        LessonAccount account = financeService.getLessonAccountById(id);
        if (account == null) {
            throw new BusinessException(404, "课时账户不存在");
        }
        return Result.success(account);
    }

    /**
     * 课时人工调整（补课/扣课）。
     *
     * <p>以 {@code accountId} 定位账户：studentId/courseId 由服务端从账户行读取，
     * 前端无法伪造造成错扣；与 {@code GET /lesson-accounts/{id}} 路径风格一致。</p>
     */
    @PostMapping("/lesson-accounts/{id}/adjust")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:lesson-account"})
    public Result<LessonFlow> adjustLessonAccount(@PathVariable Long id,
                                                  @Valid @RequestBody LessonAccountAdjustRequest request) {
        LessonFlow flow = financeService.adjustLessons(id, request);
        // A4：课时人工调整后通知学员绑定家长（含调整前后余额；失败仅记日志）
        parentNotifyService.notifyLessonAccountAdjusted(flow);
        return Result.success(flow);
    }

    @GetMapping("/lesson-flows")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<LessonFlow>> listLessonFlows(PageQuery query) {
        return Result.success(PageResult.of(financeService.pageLessonFlows((int) query.getPageNum(), (int) query.getPageSize(),
                query.getSortField(), query.getSortOrder(), query.getKeyword())));
    }

    // ---- 续费登记（C6） ----

    @PostMapping("/renewals")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:payment"})
    public Result<PaymentRecord> createRenewal(@Valid @RequestBody PaymentRecord record) {
        // Mass assignment protection: strip server-controlled fields
        record.setId(null);
        record.setCreateTime(null);
        record.setUpdateTime(null);
        record.setVersion(null);
        record.setPromotionId(null);
        record.setOriginalAmount(null);
        record.setDiscountAmount(null);
        record.setBonusLessons(null);
        record.setUnitPrice(null);
        record.setOperatorId(CurrentUserHolder.get().getUserId());
        record.setOperatorRole("FINANCE");
        if (record.getPayTime() == null) {
            record.setPayTime(LocalDateTime.now());
        }
        PaymentRecord created = financeService.createPayment(record);
        // A4：财务续费登记后通知学员绑定家长（与家长端一键续费同口径；失败仅记日志）
        parentNotifyService.notifyPaymentRecorded(created);
        return Result.success(created);
    }

    // ---- 家长一键续费（V17） ----

    /**
     * 家长一键续费（POST /api/parent/renewals）。
     * 请求体：{ studentId, courseId, lessons(1~200), payMethod? }
     * 后端按课程单价精确计价（不信任前端金额）；同事务入账 + 流水；
     * 事务提交后通知绑定家长（异常隔离）。
     */
    @PostMapping("/parent/renewals")
    @RequireRole("PARENT")
    public Result<ParentRenewalResult> parentRenewal(@Valid @RequestBody ParentRenewalRequest request) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        ParentRenewalResult result = financeService.parentRenewal(parentUserId, request);
        // parentRenewal 为 @Transactional，返回即 commit；通知失败仅记日志
        parentNotifyService.notifyRenewalSuccess(
                financeService.getPaymentRecord(result.getPaymentId()),
                result.getRemainingLessons(), result.getCourseName());
        return Result.success(result);
    }

    // ---- 电子缴费收据（V17） ----

    /** 家长端电子收据：缴费记录学员须与当前家长绑定；未支付/不存在明确报错 */
    @GetMapping("/parent/payments/{id}/receipt")
    @RequireRole("PARENT")
    public Result<PaymentReceiptVO> parentReceipt(@PathVariable Long id) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(financeService.getParentPaymentReceipt(parentUserId, id));
    }

    /** 管理后台电子收据（打印/核对用） */
    @GetMapping("/payments/{id}/receipt")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PaymentReceiptVO> financeReceipt(@PathVariable Long id) {
        return Result.success(financeService.getPaymentReceipt(id));
    }

    // ---- 薪资规则 ----
    // 原 /salary-rules 与 /salaries/rules 重复，已删除；统一使用 SalaryController 的 /api/finance/salaries/rules。

    // ---- 营收统计（M3） ----

    @GetMapping("/statistics/revenue")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> revenueStats() {
        Map<String, Object> dashboard = statisticsService.getDashboard();
        Map<String, Object> charts = (Map<String, Object>) dashboard.get("charts");
        if (charts == null) return Result.fail(500, "统计数据获取失败");
        return Result.success(Map.of("revenueTrend", charts.get("revenueTrend")));
    }

    // ---- 家长端课时查询（共享 finance 路径） ----

    @GetMapping("/parent/students/{studentId}/lesson-account")
    @RequireRole("PARENT")
    public Result<List<LessonAccount>> childAccountsByStudentId(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        return Result.success(financeService.getByStudentId(studentId));
    }

    @GetMapping("/parent/students/{studentId}/lesson-flows")
    @RequireRole("PARENT")
    public Result<PageResult<LessonFlow>> childFlowsByStudentId(@PathVariable Long studentId,
                                                                 PageQuery query) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        return Result.success(PageResult.of(financeService.pageFlowsByStudentId(
                studentId, (int) query.getPageNum(), (int) query.getPageSize())));
    }

    /** 家长端：学员历史欠费汇总（考勤欠费课时 + 折合金额） */
    @GetMapping("/parent/students/{studentId}/arrears")
    @RequireRole("PARENT")
    public Result<Map<String, Object>> childArrears(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        checkParentBinding(parentUserId, studentId);
        return Result.success(financeService.getStudentArrears(studentId));
    }

    /**
     * 校验家长是否与学员存在绑定关系（行级数据隔离）
     */
    private void checkParentBinding(Long parentUserId, Long studentId) {
        Long count = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (count == 0) {
            throw new BusinessException(403, "无权访问该学员数据");
        }
    }
}
