package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.risk.dto.RiskStudentVO;
import com.pzhu.eduadmin.modules.risk.service.RiskWarningService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.TeacherLeaveMapper;
import com.pzhu.eduadmin.modules.statistics.service.DashboardTodoService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DashboardTodoService 单元测试（1A 补齐）。
 * 覆盖：角色可见范围裁剪、风险待跟进复用、查询失败隔离、合并条数上限。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("统一待办工作台聚合服务")
class DashboardTodoServiceTest {

    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private LeaveRequestMapper leaveRequestMapper;
    @Mock private ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    @Mock private TeacherLeaveMapper teacherLeaveMapper;
    @Mock private RefundRecordMapper refundRecordMapper;
    @Mock private RiskWarningService riskWarningService;
    @Mock private EntityNameResolver nameResolver;
    @Mock private UserMapper userMapper;
    @Mock private com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialBookingMapper;
    @Mock private com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper leadInfoMapper;

    private DashboardTodoService service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, LeaveRequest.class);
        TableInfoHelper.initTableInfo(asst, ScheduleAdjustRequest.class);
        TableInfoHelper.initTableInfo(asst, TeacherLeave.class);
        TableInfoHelper.initTableInfo(asst, RefundRecord.class);
        TableInfoHelper.initTableInfo(asst, com.pzhu.eduadmin.modules.lead.entity.LeadInfo.class);
        // INC-157：试听计数/明细 wrapper 使用 Lambda 列名，需要实体列缓存
        TableInfoHelper.initTableInfo(asst, com.pzhu.eduadmin.modules.lead.entity.TrialBooking.class);
    }

    @BeforeEach
    void setUp() {
        service = new DashboardTodoService(enrollmentMapper, leaveRequestMapper,
                scheduleAdjustRequestMapper, teacherLeaveMapper, refundRecordMapper,
                riskWarningService, nameResolver, userMapper, trialBookingMapper, leadInfoMapper);
        lenient().when(enrollmentMapper.selectCount(any())).thenReturn(3L);
        lenient().when(leaveRequestMapper.selectCount(any())).thenReturn(2L);
        lenient().when(scheduleAdjustRequestMapper.selectCount(any())).thenReturn(1L);
        lenient().when(teacherLeaveMapper.selectCount(any())).thenReturn(2L);
        lenient().when(teacherLeaveMapper.selectPage(any(), any()))
                .thenReturn(new Page<>());
        lenient().when(refundRecordMapper.selectCount(any())).thenReturn(4L);
        lenient().when(trialBookingMapper.selectCount(any())).thenReturn(0L);
        lenient().when(leadInfoMapper.selectCount(any())).thenReturn(0L);
        lenient().when(leadInfoMapper.selectPage(any(), any())).thenReturn(new Page<>());
        lenient().when(nameResolver.getStudentName(any())).thenReturn("张小明");
        lenient().when(nameResolver.getCourseName(any())).thenReturn("钢琴基础");
    }

    private Page<Enrollment> enrollmentPage() {
        Page<Enrollment> page = new Page<>(1, 5);
        Enrollment e = new Enrollment();
        e.setId(1L);
        e.setStudentId(5L);
        e.setCourseId(10L);
        e.setParentUserId(7L);
        page.setRecords(List.of(e));
        return page;
    }

    private RiskStudentVO riskVO(Long studentId, int score) {
        RiskStudentVO vo = new RiskStudentVO();
        vo.setStudentId(studentId);
        vo.setRiskScore(score);
        vo.setRiskLevel("HIGH");
        vo.setSuggestedAction("尽快联系家长沟通缺勤原因");
        return vo;
    }

    @Test
    @DisplayName("教务角色：可见报名/请假/调课/风险，退费不可见且不查询")
    void eduAdmin_refundHidden() {
        when(enrollmentMapper.selectPage(any(), any())).thenReturn(enrollmentPage());
        when(riskWarningService.listRiskWarnings(eq("HIGH"), any(), any(), any(), eq(0)))
                .thenReturn(List.of(riskVO(5L, 90)));

        Map<String, Object> result = service.collect("EDU_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        Map<String, DashboardTodoService.TodoCategory> byKey = categories.stream()
                .collect(java.util.stream.Collectors.toMap(
                        DashboardTodoService.TodoCategory::key, c -> c));
        assertThat(byKey.get("enrollment").visible()).isTrue();
        assertThat(byKey.get("enrollment").count()).isEqualTo(3);
        assertThat(byKey.get("leave").visible()).isTrue();
        assertThat(byKey.get("teacherLeave").visible()).isTrue();
        assertThat(byKey.get("teacherLeave").count()).isEqualTo(2);
        assertThat(byKey.get("adjust").visible()).isTrue();
        assertThat(byKey.get("risk").count()).isEqualTo(1);
        assertThat(byKey.get("refund").visible()).isFalse();
        assertThat(byKey.get("refund").count()).isZero();
        verify(refundRecordMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("待确认试听（V19）：教务可见、计数与直达路由预置筛选")
    void trialCategory_visibleForEdu() {
        when(trialBookingMapper.selectCount(any())).thenReturn(2L);
        Page<com.pzhu.eduadmin.modules.lead.entity.TrialBooking> trialPage =
                new Page<>(1, 5);
        com.pzhu.eduadmin.modules.lead.entity.TrialBooking booking =
                new com.pzhu.eduadmin.modules.lead.entity.TrialBooking();
        booking.setId(9L);
        booking.setStudentName("周子墨");
        booking.setCourseId(6L);
        booking.setStatus(0);
        booking.setPreferredDate(java.time.LocalDate.of(2026, 12, 5));
        booking.setCreatedAt(java.time.LocalDateTime.now());
        trialPage.setRecords(List.of(booking));
        when(trialBookingMapper.selectPage(any(), any())).thenReturn(trialPage);

        Map<String, Object> result = service.collect("EDU_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        DashboardTodoService.TodoCategory trial = categories.stream()
                .filter(c -> "trial".equals(c.key())).findFirst().orElseThrow();
        assertThat(trial.visible()).isTrue();
        assertThat(trial.count()).isEqualTo(2);
        assertThat(trial.route()).isEqualTo("/edu/lead-trial");
        assertThat(trial.query()).containsEntry("tab", "trial").containsEntry("status", 0);
        // 摘要条目出现试听项
        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoItem> items =
                (List<DashboardTodoService.TodoItem>) result.get("items");
        assertThat(items.stream().anyMatch(i -> "trial".equals(i.key())
                && i.title().contains("周子墨"))).isTrue();
    }

    @Test
    @DisplayName("INC-157：试听角标计数与首页明细使用同一过滤口径（都排除已过期望日期）")
    void trialCountAndItems_shareSameFilter() {
        when(trialBookingMapper.selectCount(any())).thenReturn(1L);
        when(trialBookingMapper.selectPage(any(), any())).thenReturn(new Page<>(1, 5));

        service.collect("EDU_ADMIN");

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>> countWrapper =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(trialBookingMapper).selectCount(countWrapper.capture());
        String countSql = countWrapper.getValue().getSqlSegment();

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>> pageWrapper =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(trialBookingMapper).selectPage(any(), pageWrapper.capture());
        String pageSql = pageWrapper.getValue().getSqlSegment();

        // 两处都必须带上「期望日期未过期」这一条件，否则角标与点进去的条数会不一致
        assertThat(countSql).contains("preferred_date");
        assertThat(pageSql).contains("preferred_date");
        assertThat(pageSql).contains("status");
    }

    @Test
    @DisplayName("财务角色：试听分类不可见且不查询")
    void trialCategory_hiddenForFinance() {
        Map<String, Object> result = service.collect("FINANCE");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        DashboardTodoService.TodoCategory trial = categories.stream()
                .filter(c -> "trial".equals(c.key())).findFirst().orElseThrow();
        assertThat(trial.visible()).isFalse();
        verify(trialBookingMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("到期需回访潜客：教务可见、路由与筛选参数正确")
    void leadFollowUpCategory_visibleForEdu() {
        when(leadInfoMapper.selectCount(any())).thenReturn(2L);
        com.pzhu.eduadmin.modules.lead.entity.LeadInfo lead =
                new com.pzhu.eduadmin.modules.lead.entity.LeadInfo();
        lead.setId(20L);
        lead.setStudentName("林小满");
        lead.setStatus(1);
        lead.setNextFollowUpAt(java.time.LocalDateTime.now().minusDays(1));
        lead.setUpdatedAt(java.time.LocalDateTime.now());
        Page<com.pzhu.eduadmin.modules.lead.entity.LeadInfo> leadPage = new Page<>(1, 5);
        leadPage.setRecords(List.of(lead));
        when(leadInfoMapper.selectPage(any(), any())).thenReturn(leadPage);

        Map<String, Object> result = service.collect("EDU_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        DashboardTodoService.TodoCategory category = categories.stream()
                .filter(c -> "leadFollowUp".equals(c.key())).findFirst().orElseThrow();
        assertThat(category.visible()).isTrue();
        assertThat(category.count()).isEqualTo(2);
        assertThat(category.route()).isEqualTo("/edu/lead-trial");
        assertThat(category.query()).containsEntry("tab", "leads").containsEntry("followUpDue", "1");
        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoItem> items =
                (List<DashboardTodoService.TodoItem>) result.get("items");
        assertThat(items.stream().anyMatch(i -> "leadFollowUp".equals(i.key())
                && i.title().contains("林小满"))).isTrue();
    }

    @Test
    @DisplayName("财务角色：到期回访分类不可见且不查询")
    void leadFollowUpCategory_hiddenForFinance() {
        Map<String, Object> result = service.collect("FINANCE");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        DashboardTodoService.TodoCategory category = categories.stream()
                .filter(c -> "leadFollowUp".equals(c.key())).findFirst().orElseThrow();
        assertThat(category.visible()).isFalse();
        verify(leadInfoMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("财务角色：仅退费可见，教务类接口不查询")
    void finance_seesOnlyRefund() {
        Map<String, Object> result = service.collect("FINANCE");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        Map<String, DashboardTodoService.TodoCategory> byKey = categories.stream()
                .collect(java.util.stream.Collectors.toMap(
                        DashboardTodoService.TodoCategory::key, c -> c));
        assertThat(byKey.get("refund").visible()).isTrue();
        assertThat(byKey.get("refund").count()).isEqualTo(4);
        assertThat(byKey.get("enrollment").visible()).isFalse();
        verify(enrollmentMapper, never()).selectCount(any());
        verify(riskWarningService, never()).listRiskWarnings(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("风险待跟进复用 listRiskWarnings(HIGH, followUpStatus=0)")
    void riskReusesExistingQuery() {
        when(riskWarningService.listRiskWarnings(eq("HIGH"), any(), any(), any(), eq(0)))
                .thenReturn(List.of(riskVO(5L, 90), riskVO(6L, 80)));

        Map<String, Object> result = service.collect("EDU_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        DashboardTodoService.TodoCategory risk = categories.stream()
                .filter(c -> "risk".equals(c.key())).findFirst().orElseThrow();
        assertThat(risk.count()).isEqualTo(2);
        // 高风险条目按风险分倒序取前 5，risk 行无路由（前端切页签）
        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoItem> items =
                (List<DashboardTodoService.TodoItem>) result.get("items");
        assertThat(items.stream().anyMatch(i -> "risk".equals(i.key()) && i.route() == null)).isTrue();
    }

    @Test
    @DisplayName("查询失败隔离：报名计数抛异常 → 该类归零，其余分类不受影响")
    void failureIsolation() {
        when(enrollmentMapper.selectCount(any())).thenThrow(new RuntimeException("db down"));

        Map<String, Object> result = service.collect("SUPER_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        Map<String, DashboardTodoService.TodoCategory> byKey = categories.stream()
                .collect(java.util.stream.Collectors.toMap(
                        DashboardTodoService.TodoCategory::key, c -> c));
        assertThat(byKey.get("enrollment").count()).isZero();
        assertThat(byKey.get("leave").count()).isEqualTo(2);
        assertThat(byKey.get("refund").count()).isEqualTo(4);
    }

    @Test
    @DisplayName("合并条目按创建时间倒序且总数不超过 10")
    void itemsMergedAndLimited() {
        Page<Enrollment> page = new Page<>(1, 5);
        java.util.List<Enrollment> records = new java.util.ArrayList<>();
        for (long i = 1; i <= 7; i++) {
            Enrollment e = new Enrollment();
            e.setId(i);
            e.setStudentId(5L);
            e.setCourseId(10L);
            e.setCreateTime(java.time.LocalDateTime.now().minusMinutes(i));
            records.add(e);
        }
        page.setRecords(records);
        when(enrollmentMapper.selectPage(any(), any())).thenReturn(page);

        Page<LeaveRequest> leavePage = new Page<>(1, 5);
        LeaveRequest lr = new LeaveRequest();
        lr.setId(99L);
        lr.setStudentId(5L);
        // 30 秒前明确晚于 enrollment（now-1min），避免同分钟毫秒竞态翻转排序
        lr.setCreateTime(java.time.LocalDateTime.now().minusSeconds(30));
        leavePage.setRecords(List.of(lr));
        when(leaveRequestMapper.selectPage(any(), any())).thenReturn(leavePage);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of());
        // V19：试听摘要默认空页（无待确认试听）
        lenient().when(trialBookingMapper.selectPage(any(), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>());

        Map<String, Object> result = service.collect("SUPER_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoItem> items =
                (List<DashboardTodoService.TodoItem>) result.get("items");
        assertThat(items).hasSizeLessThanOrEqualTo(10);
        // 第一条应为最新（请假条目，30 秒前）
        assertThat(items.get(0).key()).isEqualTo("leave");
    }

    @Test
    @DisplayName("分类定义带跳转路由与筛选参数（status=1 / tab=leaveAudit）")
    void categoriesCarryRoutesAndQuery() {
        Map<String, Object> result = service.collect("SUPER_ADMIN");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        Map<String, DashboardTodoService.TodoCategory> byKey = categories.stream()
                .collect(java.util.stream.Collectors.toMap(
                        DashboardTodoService.TodoCategory::key, c -> c));
        assertThat(byKey.get("enrollment").route()).isEqualTo("/edu/enrollments");
        assertThat(byKey.get("enrollment").query()).containsEntry("status", 1);
        assertThat(byKey.get("leave").route()).isEqualTo("/edu/attendances");
        assertThat(byKey.get("leave").query()).containsEntry("tab", "leaveAudit");
        assertThat(byKey.get("teacherLeave").route()).isEqualTo("/edu/teacher-leaves");
        assertThat(byKey.get("teacherLeave").query()).containsEntry("status", 1);
        assertThat(byKey.get("refund").route()).isEqualTo("/finance/refunds");
        assertThat(byKey.get("adjust").route()).isEqualTo("/edu/adjust-audit");
        assertThat(byKey.get("risk").route()).isNull();
    }

    @Test
    @DisplayName("教师/家长等未授权角色：全部分类不可见且不查询")
    void unauthorizedRole_seesNothing() {
        Map<String, Object> result = service.collect("TEACHER");

        @SuppressWarnings("unchecked")
        List<DashboardTodoService.TodoCategory> categories =
                (List<DashboardTodoService.TodoCategory>) result.get("categories");
        assertThat(categories).allSatisfy(c -> assertThat(c.visible()).isFalse());
        assertThat(result.get("items")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .isEmpty();
        verify(enrollmentMapper, never()).selectCount(any());
        verify(teacherLeaveMapper, never()).selectCount(any());
    }
}
