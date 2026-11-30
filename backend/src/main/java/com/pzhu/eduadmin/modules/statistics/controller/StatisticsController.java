package com.pzhu.eduadmin.modules.statistics.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.statistics.entity.OperationLog;
import com.pzhu.eduadmin.modules.statistics.entity.Organization;
import com.pzhu.eduadmin.modules.statistics.entity.StatisticsSnapshot;
import com.pzhu.eduadmin.modules.statistics.service.DashboardTodoService;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class StatisticsController {

    private final StatisticsService statisticsService;
    private final DashboardTodoService dashboardTodoService;

    @GetMapping("/statistics")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<PageResult<StatisticsSnapshot>> listSnapshots(PageQuery query) {
        return Result.success(PageResult.of(statisticsService.pageSnapshots((int) query.getPageNum(), (int) query.getPageSize())));
    }

    @GetMapping("/organization")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    public Result<Organization> getOrganization() {
        return Result.success(statisticsService.getOrganization());
    }

    @PutMapping("/organization")
    @RequireRole({"SUPER_ADMIN"})
    @RequirePermission({"menu:organization"})
    public Result<Organization> updateOrganization(@Valid @RequestBody Organization organization) {
        // Mass assignment protection: createTime/updateTime are server-controlled, prevent overwrite on update
        organization.setCreateTime(null);
        organization.setUpdateTime(null);
        return Result.success(statisticsService.updateOrganization(organization));
    }

    @GetMapping("/logs")
    @RequireRole({"SUPER_ADMIN"})
    @Deprecated
    public Result<PageResult<OperationLog>> listLogs(PageQuery query) {
        return listOperationLogs(query, null, null, null, null);
    }

    @GetMapping("/operation-logs")
    @RequireRole({"SUPER_ADMIN"})
    public Result<PageResult<OperationLog>> listOperationLogs(PageQuery query,
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId) {
        return Result.success(PageResult.of(statisticsService.pageOperationLogs((int) query.getPageNum(), (int) query.getPageSize(),
                query.getKeyword(), query.getSortField(), query.getSortOrder(), operatorId, module, targetType, targetId)));
    }

    @GetMapping("/dashboard")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> dashboard() {
        Map<String, Object> data = statisticsService.getDashboard();
        // 教务可以进看板，但不该看到营收类指标：在 Controller 层浅拷贝后裁剪，
        // 避免直接改 getDashboard() 返回的对象污染 @Cacheable 缓存
        LoginUser current = CurrentUserHolder.get();
        if (current != null && "EDU_ADMIN".equals(current.getRoleCode())) {
            Map<String, Object> copy = new HashMap<>(data);
            Object cardsRaw = copy.get("cards");
            if (cardsRaw instanceof Map) {
                Map<String, Object> cards = new HashMap<>((Map<String, Object>) cardsRaw);
                cards.remove("monthlyRevenue");
                copy.put("cards", cards);
            }
            Object chartsRaw = copy.get("charts");
            if (chartsRaw instanceof Map) {
                Map<String, Object> charts = new HashMap<>((Map<String, Object>) chartsRaw);
                charts.remove("revenueTrend");
                copy.put("charts", charts);
            }
            return Result.success(copy);
        }
        return Result.success(data);
    }

    /**
     * 统一待办工作台（聚合计数 + 最新摘要）。
     * <p>路径 {@code GET /api/admin/dashboard/todos}，角色可见范围与 /dashboard 一致：
     * SUPER_ADMIN 全量、EDU_ADMIN 教务类（报名/请假/调课/风险）、FINANCE 仅退费；
     * 具体裁剪在 {@link DashboardTodoService#collect} 内完成。</p>
     */
    @GetMapping("/dashboard/todos")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    public Result<Map<String, Object>> dashboardTodos() {
        LoginUser current = CurrentUserHolder.get();
        return Result.success(dashboardTodoService.collect(
                current != null ? current.getRoleCode() : null));
    }

    @GetMapping("/statistics/enrollments")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> enrollmentStats() {
        Map<String, Object> dashboard = statisticsService.getDashboard();
        Map<String, Object> cards = (Map<String, Object>) dashboard.get("cards");
        if (cards == null) return Result.fail(500, "统计数据获取失败");
        return Result.success(Map.of("activeStudents", cards.get("activeStudents")));
    }

    @GetMapping("/statistics/attendance-rate")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> attendanceRateStats() {
        Map<String, Object> dashboard = statisticsService.getDashboard();
        Map<String, Object> cards = (Map<String, Object>) dashboard.get("cards");
        if (cards == null) return Result.fail(500, "统计数据获取失败");
        return Result.success(Map.of("attendanceRate", cards.get("attendanceRate")));
    }

    @GetMapping("/statistics/lesson-consumption")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> lessonConsumptionStats() {
        Map<String, Object> dashboard = statisticsService.getDashboard();
        Map<String, Object> charts = (Map<String, Object>) dashboard.get("charts");
        if (charts == null) return Result.fail(500, "统计数据获取失败");
        return Result.success(Map.of("lessonTrend", charts.get("lessonTrend")));
    }

    @GetMapping("/statistics/revenue")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<Map<String, Object>> revenueStats() {
        Map<String, Object> dashboard = statisticsService.getDashboard();
        Map<String, Object> charts = (Map<String, Object>) dashboard.get("charts");
        // 与兄弟接口保持一致的判空，防止 charts 为 null 时 NPE
        if (charts == null) return Result.fail(500, "统计数据获取失败");
        return Result.success(Map.of("revenueTrend", charts.get("revenueTrend")));
    }

    @GetMapping("/statistics/teacher-workload")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<Object> teacherWorkload(@RequestParam(defaultValue = "") String month) {
        return Result.success(statisticsService.getTeacherWorkload(month));
    }

    @GetMapping("/statistics/student-loss")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    public Result<Object> studentLoss() {
        return Result.success(statisticsService.getStudentLossTrend());
    }

    @GetMapping("/statistics/class-activity")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN", "FINANCE"})
    public Result<java.util.List<java.util.Map<String, Object>>> classActivity() {
        return Result.success(statisticsService.getClassActivity());
    }

    @GetMapping("/statistics/course-profit")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<java.util.List<java.util.Map<String, Object>>> courseProfit() {
        return Result.success(statisticsService.getCourseProfit());
    }

    @GetMapping("/statistics/payment-rate")
    @RequireRole({"SUPER_ADMIN", "FINANCE"})
    public Result<java.util.List<java.util.Map<String, Object>>> paymentRate() {
        return Result.success(statisticsService.getPaymentRate());
    }

    /** 招生转化漏斗（V19）：各阶段人数、预约率/到店率/总转化率与渠道分布 */
    @GetMapping("/statistics/lead-funnel")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<Map<String, Object>> leadFunnel() {
        return Result.success(statisticsService.getLeadFunnel());
    }
}
