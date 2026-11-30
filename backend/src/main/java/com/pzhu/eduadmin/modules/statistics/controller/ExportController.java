package com.pzhu.eduadmin.modules.statistics.controller;

import com.pzhu.eduadmin.modules.finance.service.FinanceReportService;
import com.pzhu.eduadmin.modules.statistics.service.ExportService;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/api/export")
@RequiredArgsConstructor
public class ExportController {

    private final ExportService exportService;
    private final FinanceReportService financeReportService;

    /** V24：月度财务对账单（流式导出，单月 ≤ 50000 行） */
    @GetMapping("/reconciliation")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:finance-report"})
    public void exportReconciliation(HttpServletResponse response,
                                     @RequestParam String month) throws IOException {
        financeReportService.exportReconciliation(response, month);
    }

    @GetMapping("/payments")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:payment"})
    public void exportPayments(HttpServletResponse response,
                               @RequestParam(required = false) String startDate,
                               @RequestParam(required = false) String endDate) throws IOException {
        exportService.exportPayments(response, startDate, endDate);
    }

    @GetMapping("/lesson-flows")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:lesson-flow"})
    public void exportLessonFlows(HttpServletResponse response,
                                  @RequestParam(required = false) String startDate,
                                  @RequestParam(required = false) String endDate) throws IOException {
        exportService.exportLessonFlows(response, startDate, endDate);
    }

    @GetMapping("/salaries")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    @RequirePermission({"menu:salary"})
    public void exportSalaries(HttpServletResponse response,
                               @RequestParam(required = false) String month) throws IOException {
        exportService.exportSalaries(response, month);
    }

    @GetMapping("/risk-students")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    @RequirePermission({"menu:dashboard"})
    public void exportRiskStudents(HttpServletResponse response,
                                   @RequestParam(required = false) String level,
                                   @RequestParam(required = false) Long classId,
                                   @RequestParam(required = false) Long courseId) throws IOException {
        exportService.exportRiskStudents(response, level, classId, courseId);
    }
}
