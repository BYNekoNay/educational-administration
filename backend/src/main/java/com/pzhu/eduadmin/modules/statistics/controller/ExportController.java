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
                               @RequestParam(required = false) String endDate,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) Integer payType) throws IOException {
        exportService.exportPayments(response, startDate, endDate, keyword, payType);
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

    /** 风险名单含学员姓名、剩余课时、风险等级等教务敏感数据：仅超管/教务可导出，财务不可 */
    @GetMapping("/risk-students")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:dashboard"})
    public void exportRiskStudents(HttpServletResponse response,
                                   @RequestParam(required = false) String level,
                                   @RequestParam(required = false) Long classId,
                                   @RequestParam(required = false) Long courseId) throws IOException {
        exportService.exportRiskStudents(response, level, classId, courseId);
    }

    // ==================== P1 列表导出（与对应列表控制器同角色/权限） ====================

    /** 学员列表导出；与 StudentController 列表一致：SUPER_ADMIN/EDU_ADMIN + menu:student */
    @GetMapping("/students")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:student"})
    public void exportStudents(HttpServletResponse response,
                               @RequestParam(required = false) String keyword,
                               @RequestParam(required = false) Integer status,
                               @RequestParam(required = false) Long classId,
                               @RequestParam(required = false) Long teacherId) throws IOException {
        exportService.exportStudents(response, keyword, status, classId, teacherId);
    }

    /** 排课列表导出；与 ScheduleController 列表一致：SUPER_ADMIN/EDU_ADMIN（无菜单权限码） */
    @GetMapping("/schedules")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public void exportSchedules(HttpServletResponse response,
                                @RequestParam(required = false) String dateFrom,
                                @RequestParam(required = false) String dateTo,
                                @RequestParam(required = false) Long teacherId,
                                @RequestParam(required = false) Long classId,
                                @RequestParam(required = false) Integer status,
                                @RequestParam(required = false) String keyword) throws IOException {
        exportService.exportSchedules(response, dateFrom, dateTo, teacherId, classId, status, keyword);
    }

    /** 报名列表导出；与 EnrollmentController 列表一致：SUPER_ADMIN/EDU_ADMIN + menu:enrollment */
    @GetMapping("/enrollments")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:enrollment"})
    public void exportEnrollments(HttpServletResponse response,
                                  @RequestParam(required = false) Integer status,
                                  @RequestParam(required = false) String keyword,
                                  @RequestParam(required = false) Long courseId,
                                  @RequestParam(required = false) Long classId,
                                  @RequestParam(required = false) String dateFrom,
                                  @RequestParam(required = false) String dateTo) throws IOException {
        exportService.exportEnrollments(response, status, keyword, courseId, classId, dateFrom, dateTo);
    }

    /** 退费列表导出；与 FinanceController 退费列表一致：SUPER_ADMIN/FINANCE */
    @GetMapping("/refunds")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public void exportRefunds(HttpServletResponse response,
                              @RequestParam(required = false) Integer status,
                              @RequestParam(required = false) String keyword,
                              @RequestParam(required = false) String startDate,
                              @RequestParam(required = false) String endDate) throws IOException {
        exportService.exportRefunds(response, status, keyword, startDate, endDate);
    }

    /** 班级列表导出；与 CourseController 班级列表一致：SUPER_ADMIN/EDU_ADMIN（无菜单权限码） */
    @GetMapping("/classes")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public void exportClasses(HttpServletResponse response,
                              @RequestParam(required = false) String keyword,
                              @RequestParam(required = false) Long courseId,
                              @RequestParam(required = false) Long teacherId,
                              @RequestParam(required = false) Integer status) throws IOException {
        exportService.exportClasses(response, keyword, courseId, teacherId, status);
    }

    /** 考级列表导出；与 ExamController 考级报名列表一致：SUPER_ADMIN/EDU_ADMIN */
    @GetMapping("/exams")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public void exportExams(HttpServletResponse response,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) Integer status,
                            @RequestParam(required = false) Long examId) throws IOException {
        exportService.exportExams(response, keyword, status, examId);
    }
}
