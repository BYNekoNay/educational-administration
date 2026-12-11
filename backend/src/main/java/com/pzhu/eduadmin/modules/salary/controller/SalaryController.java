package com.pzhu.eduadmin.modules.salary.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.common.dto.BatchIdsRequest;
import com.pzhu.eduadmin.common.dto.BatchResult;
import com.pzhu.eduadmin.modules.salary.entity.SalaryAdjustment;
import com.pzhu.eduadmin.modules.salary.entity.SalaryRule;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.service.SalaryService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/finance/salaries")
@RequiredArgsConstructor
@RequirePermission({"menu:salary"})
public class SalaryController {

    private final SalaryService salaryService;

    // ---- 薪资规则 ----
    @GetMapping("/rules")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<SalaryRule>> listRules(PageQuery query) {
        return Result.success(PageResult.of(salaryService.pageSalaryRules((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), query.getSortField(), query.getSortOrder())));
    }

    @PostMapping("/rules")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<SalaryRule> createRule(@Valid @RequestBody SalaryRule rule) {
        // Mass assignment protection: strip server-controlled fields
        rule.setId(null);
        rule.setCreateTime(null);
        rule.setUpdateTime(null);
        return Result.success(salaryService.createSalaryRule(rule));
    }

    @PutMapping("/rules/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<SalaryRule> updateRule(@PathVariable Long id, @RequestBody SalaryRule rule) {
        rule.setId(id);
        // Mass assignment protection: 剥离服务端控制的审计字段（与 createRule 一致）
        rule.setCreateTime(null);
        rule.setUpdateTime(null);
        return Result.success(salaryService.updateSalaryRule(rule));
    }

    @DeleteMapping("/rules/{id}")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<Void> deleteRule(@PathVariable Long id) {
        salaryService.deleteSalaryRule(id);
        return Result.success();
    }

    // ---- 薪资列表 ----
    @GetMapping
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<TeacherSalary>> listSalaries(PageQuery query,
                                                           @RequestParam(required = false) Integer status,
                                                           @RequestParam(required = false) String month) {
        return Result.success(PageResult.of(salaryService.pageTeacherSalaries((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), status, month, query.getSortField(), query.getSortOrder())));
    }

    @PostMapping({"/calculate", ""})
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<TeacherSalary> calculate(@RequestBody Map<String, Object> body) {
        Object teacherIdObj = body.get("teacherId");
        if (teacherIdObj == null) throw new BusinessException(400, "teacherId不能为空");
        Long teacherId;
        try {
            teacherId = Long.valueOf(teacherIdObj.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "teacherId格式不正确");
        }

        // 安全类型转换，防止客户端传入数字类型导致 ClassCastException
        Object salaryMonthObj = body.get("salaryMonth");
        String salaryMonth = salaryMonthObj != null ? String.valueOf(salaryMonthObj) : null;
        if (salaryMonth == null || salaryMonth.isBlank()) throw new BusinessException(400, "salaryMonth不能为空");

        BigDecimal bonusAmount = BigDecimal.ZERO;
        if (body.get("bonusAmount") != null) {
            try {
                bonusAmount = new BigDecimal(body.get("bonusAmount").toString());
            } catch (NumberFormatException e) {
                throw new BusinessException(400, "bonusAmount格式不正确");
            }
            // 奖金不能为负，负向调整应走 createAdjustment 通道
            if (bonusAmount.signum() < 0) {
                throw new BusinessException(400, "bonusAmount不能为负数");
            }
        }
        boolean force = parseBoolean(body.get("force"));
        return Result.success(salaryService.calculateSalary(salaryMonth, teacherId, bonusAmount, force));
    }

    /**
     * 核算前检查：该月已完成但无有效考勤的课次（teacherId 为空时返回全部教师）。
     * 前端据此提示「先去补录」或「强制核算」，后端核算接口本身也会阻断。
     */
    @GetMapping("/attendance-gaps")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<java.util.List<Map<String, Object>>> attendanceGaps(
            @RequestParam String month,
            @RequestParam(required = false) Long teacherId) {
        return Result.success(salaryService.listAttendanceGaps(month, teacherId));
    }

    private boolean parseBoolean(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        return value != null && "true".equalsIgnoreCase(String.valueOf(value));
    }

    /**
     * 一键结算指定月份的全部教师薪资
     */
    @PostMapping("/calculate-batch")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<Map<String, Object>> calculateBatch(@RequestBody Map<String, Object> body) {
        Object salaryMonthObj = body.get("salaryMonth");
        String salaryMonth = salaryMonthObj != null ? String.valueOf(salaryMonthObj) : null;
        if (salaryMonth == null || salaryMonth.isBlank()) throw new BusinessException(400, "salaryMonth不能为空");

        BigDecimal bonusAmount = BigDecimal.ZERO;
        if (body.get("bonusAmount") != null) {
            try {
                bonusAmount = new BigDecimal(body.get("bonusAmount").toString());
            } catch (NumberFormatException e) {
                throw new BusinessException(400, "bonusAmount格式不正确");
            }
            if (bonusAmount.signum() < 0) {
                throw new BusinessException(400, "bonusAmount不能为负数");
            }
        }
        boolean force = parseBoolean(body.get("force"));
        return Result.success(salaryService.calculateBatchSalary(salaryMonth, bonusAmount, force));
    }

    @PutMapping("/{id}/confirm")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<TeacherSalary> confirm(@PathVariable Long id) {
        return Result.success(salaryService.confirmSalary(id));
    }

    @PutMapping("/{id}/pay")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<TeacherSalary> pay(@PathVariable Long id) {
        return Result.success(salaryService.paySalary(id));
    }

    /** 批量确认：逐条独立处理，单条失败不影响其他；复用单条确认业务逻辑与操作日志。 */
    @PostMapping("/batch-confirm")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<BatchResult> batchConfirm(@RequestBody BatchIdsRequest request) {
        return Result.success(batchSalary(request, salaryService::confirmSalary, "确认薪资"));
    }

    /** 批量发放：逐条独立处理，单条失败不影响其他；复用单条发放业务逻辑与操作日志。 */
    @PostMapping("/batch-pay")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<BatchResult> batchPay(@RequestBody BatchIdsRequest request) {
        return Result.success(batchSalary(request, salaryService::paySalary, "发放薪资"));
    }

    private BatchResult batchSalary(BatchIdsRequest request,
                                    java.util.function.LongFunction<TeacherSalary> action,
                                    String actionName) {
        if (request == null || request.getIds() == null || request.getIds().isEmpty()) {
            throw new BusinessException(400, "ids不能为空");
        }
        BatchResult result = new BatchResult();
        for (Long id : new java.util.LinkedHashSet<>(request.getIds())) {
            if (id == null) {
                result.fail(null, "薪资ID不能为空");
                continue;
            }
            try {
                action.apply(id);
                result.success();
            } catch (Exception e) {
                result.fail(id, e.getMessage() != null ? e.getMessage() : actionName + "失败");
            }
        }
        return result;
    }

    @PutMapping("/{id}/void")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<TeacherSalary> voidSalary(@PathVariable Long id) {
        return Result.success(salaryService.voidSalary(id));
    }

    // ---- 薪资调整 ----
    @GetMapping("/adjustments")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<SalaryAdjustment>> listAdjustments(PageQuery query) {
        return Result.success(PageResult.of(salaryService.pageSalaryAdjustments((int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PostMapping("/adjustments")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<SalaryAdjustment> createAdjustment(@RequestBody Map<String, Object> body) {
        Object salaryIdObj = body.get("salaryId");
        if (salaryIdObj == null) throw new BusinessException(400, "salaryId不能为空");
        Long salaryId;
        try {
            salaryId = Long.valueOf(salaryIdObj.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "salaryId格式不正确");
        }

        Object adjustAmountObj = body.get("adjustAmount");
        if (adjustAmountObj == null) throw new BusinessException(400, "adjustAmount不能为空");
        BigDecimal adjustAmount;
        try {
            adjustAmount = new BigDecimal(adjustAmountObj.toString());
        } catch (NumberFormatException e) {
            throw new BusinessException(400, "adjustAmount格式不正确");
        }

        // 校验 reason 非空（DB 列为 NOT NULL），并安全转换类型
        Object reasonObj = body.get("reason");
        String reason = reasonObj != null ? String.valueOf(reasonObj) : null;
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(400, "调整原因不能为空");
        }
        Long operatorId = CurrentUserHolder.get().getUserId();
        return Result.success(salaryService.createAdjustment(salaryId, adjustAmount, reason, operatorId));
    }
}
