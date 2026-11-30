package com.pzhu.eduadmin.modules.finance.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.finance.service.FinanceReportService;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 财务对账与续费转化（V24）。 */
@RestController
@RequestMapping("/api/finance/reports")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "FINANCE"})
@RequirePermission("menu:finance-report")
public class FinanceReportController {

    private final FinanceReportService financeReportService;

    @GetMapping("/reconciliation")
    public Result<Map<String, Object>> reconciliation(
            @RequestParam(required = false) String mode,
            @RequestParam(required = false) String date,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate) {
        return Result.success(financeReportService.reconciliation(mode, date, startDate, endDate));
    }

    @GetMapping("/receivable-aging")
    public Result<Map<String, Object>> receivableAging() {
        return Result.success(financeReportService.receivableAging());
    }

    @GetMapping("/renewal-conversion")
    public Result<Map<String, Object>> renewalConversion(
            @RequestParam(required = false, defaultValue = "30") Integer days) {
        return Result.success(financeReportService.renewalConversion(days));
    }
}
