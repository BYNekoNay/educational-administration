package com.pzhu.eduadmin.modules.statistics.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper;
import com.pzhu.eduadmin.modules.risk.dto.RiskStudentVO;
import com.pzhu.eduadmin.modules.risk.service.RiskWarningService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.TeacherLeaveMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统一待办工作台聚合服务：为管理后台看板返回当前角色有权处理的待办计数与最新摘要。
 *
 * <p>角色可见范围（与各业务接口的 @RequireRole 对齐）：</p>
 * <ul>
 *   <li>SUPER_ADMIN：全部五类；</li>
 *   <li>EDU_ADMIN：待审核报名 / 待审批请假 / 待审核调课 / 高风险待跟进（退费页对其 403，不展示）；</li>
 *   <li>FINANCE：待审核退费（教务类接口对其 403，不展示）。</li>
 * </ul>
 *
 * <p>风险待办复用 {@link RiskWarningService#listRiskWarnings}（level=HIGH、followUpStatus=0 待跟进），
 * 不在此重复实现风险算法。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DashboardTodoService {

    private final EnrollmentMapper enrollmentMapper;
    private final LeaveRequestMapper leaveRequestMapper;
    private final ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    private final TeacherLeaveMapper teacherLeaveMapper;
    private final RefundRecordMapper refundRecordMapper;
    private final RiskWarningService riskWarningService;
    private final EntityNameResolver nameResolver;
    private final UserMapper userMapper;
    private final TrialBookingMapper trialBookingMapper;
    private final LeadInfoMapper leadInfoMapper;

    /** 合并后的最新待办摘要条数上限 */
    static final int MAX_ITEMS = 10;
    /** 每个分类拉取的最新待办条数 */
    private static final int PER_CATEGORY_ITEMS = 5;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** 单个分类的待办计数与跳转定义 */
    public record TodoCategory(String key, String label, long count, boolean visible,
                               String route, Map<String, Object> query) {
    }

    /** 单条待办摘要 */
    public record TodoItem(String key, Long bizId, String title, String detail,
                           LocalDateTime createTime, String route, Map<String, Object> query) {
    }

    /**
     * 按角色聚合待办。任何分类查询失败都被隔离为 count=0 + 日志告警，保证看板可用性。
     *
     * @param roleCode 当前登录角色代码（SUPER_ADMIN/EDU_ADMIN/FINANCE）
     * @return { categories: List&lt;TodoCategory&gt;, items: List&lt;TodoItem&gt; }
     */
    public Map<String, Object> collect(String roleCode) {
        boolean isSuper = "SUPER_ADMIN".equals(roleCode);
        boolean seeEdu = isSuper || "EDU_ADMIN".equals(roleCode);
        boolean seeFinance = isSuper || "FINANCE".equals(roleCode);

        // ---- 分类计数（查询失败隔离）----
        long enrollmentCount = seeEdu ? safeCount("待审核报名", () ->
                enrollmentMapper.selectCount(new LambdaQueryWrapper<Enrollment>()
                        .eq(Enrollment::getStatus, 1))) : 0;
        long leaveCount = seeEdu ? safeCount("待审批请假", () ->
                leaveRequestMapper.selectCount(new LambdaQueryWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getStatus, 1))) : 0;
        long adjustCount = seeEdu ? safeCount("待审核调课", () ->
                scheduleAdjustRequestMapper.selectCount(new LambdaQueryWrapper<ScheduleAdjustRequest>()
                        .eq(ScheduleAdjustRequest::getStatus, 1))) : 0;
        long teacherLeaveCount = seeEdu ? safeCount("待审教师请假", () ->
                teacherLeaveMapper.selectCount(new LambdaQueryWrapper<TeacherLeave>()
                        .eq(TeacherLeave::getStatus, 1))) : 0;
        long refundCount = seeFinance ? safeCount("待审核退费", () ->
                refundRecordMapper.selectCount(new LambdaQueryWrapper<RefundRecord>()
                        .eq(RefundRecord::getStatus, 1))) : 0;
        long trialCount = seeEdu ? safeCount("待确认试听", () ->
                // INC-121：家长填了期望日期且该日期已过去的申请，早就不可能按原样安排了，
                // 但状态仍停在 0-待确认，一直挂在首页待办里计数只增不减，
                // 销售看久了就把这个角标当噪音忽略。这里排除已过期望日期的申请，
                // 未填期望日期的（preferred_date IS NULL）依然计入——那些才是真正待处理的。
                // INC-157：口径抽成 pendingTrialWrapper()，与首页明细共用，不再出现「角标 3 条、点进去 8 条」。
                trialBookingMapper.selectCount(pendingTrialWrapper())) : 0;
        long leadFollowUpCount = seeEdu ? safeCount("到期回访潜客", () ->
                leadInfoMapper.selectCount(new LambdaQueryWrapper<LeadInfo>()
                        .in(LeadInfo::getStatus, List.of(0, 1, 2, 3))
                        .le(LeadInfo::getNextFollowUpAt, LocalDate.now().atTime(23, 59, 59)))) : 0;
        List<RiskStudentVO> pendingHighRisk = seeEdu ? safeList("高风险待跟进", () ->
                riskWarningService.listRiskWarnings("HIGH", null, null, null, 0))
                : List.of();

        // ---- 分类定义（route/query 与管理后台路由与页面筛选参数一一对应）----
        List<TodoCategory> categories = new ArrayList<>();
        categories.add(new TodoCategory("enrollment", "待审核报名", enrollmentCount, seeEdu,
                "/edu/enrollments", Map.of("status", 1)));
        categories.add(new TodoCategory("leave", "待审批请假", leaveCount, seeEdu,
                "/edu/attendances", Map.of("tab", "leaveAudit")));
        // 教师请假（V22）：审批后需逐节指定代课教师，直达教师请假列表并预置待审筛选
        categories.add(new TodoCategory("teacherLeave", "待审教师请假", teacherLeaveCount, seeEdu,
                "/edu/teacher-leaves", Map.of("status", 1)));
        categories.add(new TodoCategory("adjust", "待审核调课", adjustCount, seeEdu,
                "/edu/adjust-audit", Map.of()));
        categories.add(new TodoCategory("refund", "待审核退费", refundCount, seeFinance,
                "/finance/refunds", Map.of("status", 1)));
        // 待确认试听（V19）：直达「潜客与试听」页试听页签并预置待确认筛选
        categories.add(new TodoCategory("trial", "待确认试听", trialCount, seeEdu,
                "/edu/lead-trial", Map.of("tab", "trial", "status", 0)));
        categories.add(new TodoCategory("leadFollowUp", "到期需回访潜客", leadFollowUpCount, seeEdu,
                "/edu/lead-trial", Map.of("tab", "leads", "followUpDue", "1")));
        // 风险面板内嵌在看板页「流失预警」页签：不跳路由，前端切换页签
        categories.add(new TodoCategory("risk", "高风险待跟进", pendingHighRisk.size(), seeEdu,
                null, Map.of()));

        // ---- 最新待办摘要（逐分类取最新 5 条，合并按时间倒序取 10 条）----
        List<TodoItem> items = new ArrayList<>();
        if (seeEdu) {
            items.addAll(latestEnrollmentItems());
            items.addAll(latestLeaveItems());
            items.addAll(latestTeacherLeaveItems());
            items.addAll(latestAdjustItems());
            items.addAll(latestTrialItems());
            items.addAll(latestLeadFollowUpItems());
            items.addAll(topRiskItems(pendingHighRisk));
        }
        if (seeFinance) {
            items.addAll(latestRefundItems());
        }
        items.sort(Comparator.comparing(TodoItem::createTime,
                Comparator.nullsLast(Comparator.reverseOrder())));
        List<TodoItem> merged = items.stream().limit(MAX_ITEMS).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("categories", categories);
        result.put("items", merged);
        return result;
    }

    // ==================== 各分类摘要构建 ====================

    private List<TodoItem> latestEnrollmentItems() {
        try {
            Page<Enrollment> page = enrollmentMapper.selectPage(new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<Enrollment>()
                            .eq(Enrollment::getStatus, 1)
                            .orderByDesc(Enrollment::getCreateTime));
            List<TodoItem> items = new ArrayList<>();
            for (Enrollment e : page.getRecords()) {
                items.add(new TodoItem("enrollment", e.getId(),
                        nameResolver.getStudentName(e.getStudentId()) + " 报名「"
                                + nameResolver.getCourseName(e.getCourseId()) + "」",
                        "待审核报名" + (e.getParentUserId() != null
                                ? " · 家长id=" + e.getParentUserId() : ""),
                        e.getCreateTime(), "/edu/enrollments", Map.of("status", 1)));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-报名 查询失败", e);
            return List.of();
        }
    }

    private List<TodoItem> latestLeaveItems() {
        try {
            Page<LeaveRequest> page = leaveRequestMapper.selectPage(new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<LeaveRequest>()
                            .eq(LeaveRequest::getStatus, 1)
                            .orderByDesc(LeaveRequest::getCreateTime));
            List<TodoItem> items = new ArrayList<>();
            for (LeaveRequest lr : page.getRecords()) {
                items.add(new TodoItem("leave", lr.getId(),
                        nameResolver.getStudentName(lr.getStudentId()) + " 申请请假",
                        StringUtils.hasText(lr.getReason())
                                ? truncate(lr.getReason(), 40) : "请假日期 " + lr.getLessonDate(),
                        lr.getCreateTime(), "/edu/attendances", Map.of("tab", "leaveAudit")));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-请假 查询失败", e);
            return List.of();
        }
    }

    /** 待审教师请假摘要（V22）：请假教师 + 时间范围/原因，直达教师请假列表 */
    private List<TodoItem> latestTeacherLeaveItems() {
        try {
            Page<TeacherLeave> page = teacherLeaveMapper.selectPage(
                    new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<TeacherLeave>()
                            .eq(TeacherLeave::getStatus, 1)
                            .orderByDesc(TeacherLeave::getCreateTime));
            List<TodoItem> items = new ArrayList<>();
            for (TeacherLeave leave : page.getRecords()) {
                items.add(new TodoItem("teacherLeave", leave.getId(),
                        nameResolver.getUserDisplayName(leave.getTeacherId()) + " 提交教师请假",
                        StringUtils.hasText(leave.getReason())
                                ? truncate(leave.getReason(), 40)
                                : "请假 " + leave.getStartDate() + " 至 " + leave.getEndDate(),
                        leave.getCreateTime(), "/edu/teacher-leaves", Map.of("status", 1)));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-教师请假 查询失败", e);
            return List.of();
        }
    }

    private List<TodoItem> latestAdjustItems() {
        try {
            Page<ScheduleAdjustRequest> page = scheduleAdjustRequestMapper.selectPage(
                    new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<ScheduleAdjustRequest>()
                            .eq(ScheduleAdjustRequest::getStatus, 1)
                            .orderByDesc(ScheduleAdjustRequest::getCreateTime));
            Set<Long> applicantIds = new HashSet<>();
            for (ScheduleAdjustRequest r : page.getRecords()) {
                if (r.getApplicantId() != null) applicantIds.add(r.getApplicantId());
            }
            Map<Long, String> applicantNames = applicantIds.isEmpty() ? Map.of()
                    : userMapper.selectBatchIds(applicantIds).stream()
                            .collect(java.util.stream.Collectors.toMap(User::getId,
                                    u -> u.getRealName() != null && !u.getRealName().isBlank()
                                            ? u.getRealName() : u.getUsername(),
                                    (a, b) -> a));
            List<TodoItem> items = new ArrayList<>();
            for (ScheduleAdjustRequest r : page.getRecords()) {
                items.add(new TodoItem("adjust", r.getId(),
                        (applicantNames.getOrDefault(r.getApplicantId(), "教师")
                                + " 发起调课申请"),
                        StringUtils.hasText(r.getReason())
                                ? truncate(r.getReason(), 40)
                                : "期望调整到 " + (r.getExpectTime() != null ? r.getExpectTime() : "待定"),
                        r.getCreateTime(), "/edu/adjust-audit", Map.of()));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-调课 查询失败", e);
            return List.of();
        }
    }

    private List<TodoItem> latestRefundItems() {
        try {
            Page<RefundRecord> page = refundRecordMapper.selectPage(new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<RefundRecord>()
                            .eq(RefundRecord::getStatus, 1)
                            .orderByDesc(RefundRecord::getCreateTime));
            List<TodoItem> items = new ArrayList<>();
            for (RefundRecord r : page.getRecords()) {
                items.add(new TodoItem("refund", r.getId(),
                        nameResolver.getStudentName(r.getStudentId()) + " 申请退费",
                        r.getAmount() != null ? "申请金额 " + r.getAmount().stripTrailingZeros().toPlainString() + " 元"
                                : "申请金额待定",
                        r.getCreateTime(), "/finance/refunds", Map.of("status", 1)));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-退费 查询失败", e);
            return List.of();
        }
    }

    /** INC-157：待确认试听的唯一口径——未确认(0) 且（未填期望日期 或 期望日期未过期）。 */
    private LambdaQueryWrapper<TrialBooking> pendingTrialWrapper() {
        return new LambdaQueryWrapper<TrialBooking>()
                .eq(TrialBooking::getStatus, 0)
                .and(w -> w.isNull(TrialBooking::getPreferredDate)
                        .or().ge(TrialBooking::getPreferredDate, LocalDate.now()))
                .orderByDesc(TrialBooking::getId);
    }

    /** 待确认试听摘要（V19）：潜客学员姓名 + 期望日期/备注，直达试听页签 */
    private List<TodoItem> latestTrialItems() {
        try {
            // INC-157：明细改用与计数完全相同的过滤条件。此前明细不过滤期望日期，
            // 已过期的申请会一直占满 PER_CATEGORY_ITEMS 名额，把真正要处理的近期试听挤出首页。
            Page<TrialBooking> page = trialBookingMapper.selectPage(new Page<>(1, PER_CATEGORY_ITEMS),
                    pendingTrialWrapper());
            List<TodoItem> items = new ArrayList<>();
            for (TrialBooking t : page.getRecords()) {
                items.add(new TodoItem("trial", t.getId(),
                        t.getStudentName() + " 申请试听「"
                                + nameResolver.getCourseName(t.getCourseId()) + "」",
                        t.getPreferredDate() != null
                                ? "期望日期 " + t.getPreferredDate()
                                : "待确认试听时间",
                        t.getCreatedAt(), "/edu/lead-trial", Map.of("tab", "trial", "status", 0)));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-试听 查询失败", e);
            return List.of();
        }
    }

    /** 到期需回访潜客摘要（V26）：按 next_follow_up_at 升序取最近 5 条。 */
    private List<TodoItem> latestLeadFollowUpItems() {
        try {
            Page<LeadInfo> page = leadInfoMapper.selectPage(new Page<>(1, PER_CATEGORY_ITEMS),
                    new LambdaQueryWrapper<LeadInfo>()
                            .in(LeadInfo::getStatus, List.of(0, 1, 2, 3))
                            .le(LeadInfo::getNextFollowUpAt, LocalDate.now().atTime(23, 59, 59))
                            .orderByAsc(LeadInfo::getNextFollowUpAt));
            List<TodoItem> items = new ArrayList<>();
            for (LeadInfo lead : page.getRecords()) {
                items.add(new TodoItem("leadFollowUp", lead.getId(),
                        lead.getStudentName() + " 待回访",
                        lead.getNextFollowUpAt() != null
                                ? "计划回访 " + lead.getNextFollowUpAt().format(TIME_FMT)
                                : "待回访",
                        lead.getUpdatedAt() != null ? lead.getUpdatedAt() : lead.getCreatedAt(),
                        "/edu/lead-trial", Map.of("tab", "leads", "followUpDue", "1")));
            }
            return items;
        } catch (Exception e) {
            log.warn("待办摘要-潜客回访 查询失败", e);
            return List.of();
        }
    }

    /** 高风险待跟进学员按风险分倒序取前 5（风险行无 createTime，用 null 落到合并列表尾部）。 */
    private List<TodoItem> topRiskItems(List<RiskStudentVO> pendingHighRisk) {
        return pendingHighRisk.stream()
                .sorted(Comparator.comparing(RiskStudentVO::getRiskScore,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(PER_CATEGORY_ITEMS)
                .map(vo -> new TodoItem("risk", vo.getStudentId(),
                        nameResolver.getStudentName(vo.getStudentId()) + "（高风险）",
                        StringUtils.hasText(vo.getSuggestedAction())
                                ? truncate(vo.getSuggestedAction(), 40)
                                : "剩余 " + vo.getRemainingLessons() + " 课时，待跟进",
                        null, null, Map.of()))
                .toList();
    }

    // ==================== 通用隔离与工具 ====================

    /** 计数查询隔离：失败返回 0 并告警，避免单个分类异常拖垮整个待办接口。 */
    private long safeCount(String label, java.util.function.Supplier<Long> query) {
        try {
            Long count = query.get();
            return count != null ? count : 0;
        } catch (Exception e) {
            log.warn("待办计数-{} 查询失败", label, e);
            return 0;
        }
    }

    private List<RiskStudentVO> safeList(String label, java.util.function.Supplier<List<RiskStudentVO>> query) {
        try {
            return query.get();
        } catch (Exception e) {
            log.warn("待办查询-{} 失败", label, e);
            return List.of();
        }
    }

    private String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
