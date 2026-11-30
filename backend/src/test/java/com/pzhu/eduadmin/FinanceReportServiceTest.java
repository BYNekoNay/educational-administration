package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.PromotionRedemption;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceReportServiceImpl;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.mapper.NotificationMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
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
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 财务对账/账龄/续费转化/流式导出（V24）单元测试。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("财务对账与续费转化")
class FinanceReportServiceTest {

    @Mock private PaymentRecordMapper paymentMapper;
    @Mock private RefundRecordMapper refundMapper;
    @Mock private PromotionRedemptionMapper redemptionMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private LessonAccountMapper accountMapper;
    @Mock private NotificationMapper notificationMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private OperationLogService operationLogService;

    private FinanceReportServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, PaymentRecord.class);
        TableInfoHelper.initTableInfo(asst, RefundRecord.class);
        TableInfoHelper.initTableInfo(asst, PromotionRedemption.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, Course.class);
        TableInfoHelper.initTableInfo(asst, Notification.class);
        TableInfoHelper.initTableInfo(asst, LessonAccount.class);
    }

    @BeforeEach
    void setUp() {
        service = new FinanceReportServiceImpl(paymentMapper, refundMapper, redemptionMapper,
                enrollmentMapper, courseMapper, accountMapper, notificationMapper,
                studentMapper, operationLogService);
        lenient().when(redemptionMapper.selectList(any())).thenReturn(List.of());
        lenient().when(studentMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of());
        lenient().when(courseMapper.selectNamesByIdsIncludeDeleted(any())).thenReturn(List.of());
    }

    private PaymentRecord payment(long id, String amount, String payTime, int payType, String discount) {
        PaymentRecord p = new PaymentRecord();
        p.setId(id);
        p.setStudentId(5L);
        p.setCourseId(10L);
        p.setAmount(new BigDecimal(amount));
        p.setDiscountAmount(new BigDecimal(discount));
        p.setOriginalAmount(new BigDecimal(amount).add(new BigDecimal(discount)));
        p.setPayType(payType);
        p.setPayTime(LocalDateTime.parse(payTime));
        p.setPayCategory(2);
        return p;
    }

    private RefundRecord refund(long id, String amount, String auditTime) {
        RefundRecord r = new RefundRecord();
        r.setId(id);
        r.setStudentId(5L);
        r.setEnrollmentId(5L);
        r.setAmount(new BigDecimal(amount));
        r.setStatus(2);
        r.setAuditTime(auditTime != null ? LocalDateTime.parse(auditTime) : null);
        r.setCreateTime(LocalDateTime.parse("2026-11-01T09:00:00"));
        r.setUpdateTime(LocalDateTime.parse("2026-11-01T09:00:00"));
        return r;
    }

    @Test
    @DisplayName("月结汇总：实收/优惠/实退/净收、支付方式占比、按日明细")
    void reconciliation_monthly() {
        when(paymentMapper.selectList(any())).thenReturn(List.of(
                payment(1, "1000.00", "2026-11-02T10:00:00", 1, "0"),
                payment(2, "500.00", "2026-11-03T11:00:00", 2, "50")));
        when(refundMapper.selectList(any())).thenReturn(List.of(refund(1, "200.00", "2026-11-15T09:00:00")));
        when(redemptionMapper.selectList(any()))
                .thenReturn(List.of(new PromotionRedemption()))
                .thenReturn(List.of(new PromotionRedemption(), new PromotionRedemption()));

        Map<String, Object> result = service.reconciliation("monthly", "2026-11", null, null);

        assertThat(result.get("grossPayment")).isEqualTo(new BigDecimal("1500.00"));
        assertThat(result.get("totalDiscount")).isEqualTo(new BigDecimal("50.00"));
        assertThat(result.get("totalRefund")).isEqualTo(new BigDecimal("200.00"));
        assertThat(result.get("netRevenue")).isEqualTo(new BigDecimal("1300.00"));
        assertThat(result.get("paymentCount")).isEqualTo(2);
        assertThat(result.get("refundCount")).isEqualTo(1);
        assertThat(result.get("redemptionCount")).isEqualTo(1);
        assertThat(result.get("revokedRedemptionCount")).isEqualTo(2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> breakdown = (List<Map<String, Object>>) result.get("payMethodBreakdown");
        assertThat(breakdown).hasSize(2);
        assertThat(breakdown.get(0).get("amount")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(breakdown.get(0).get("ratio")).isEqualTo(new BigDecimal("66.67"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> daily = (List<Map<String, Object>>) result.get("dailyItems");
        assertThat(daily).hasSize(30);
        assertThat(daily.get(1).get("income")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(daily.get(14).get("refund")).isEqualTo(new BigDecimal("200.00"));
    }

    @Test
    @DisplayName("退费按 audit_time 归属期间（查询 SQL 显式使用 audit_time）")
    void reconciliation_usesAuditTime() {
        when(paymentMapper.selectList(any())).thenReturn(List.of());
        when(refundMapper.selectList(any())).thenReturn(List.of());

        service.reconciliation("daily", "2026-11-15", null, null);

        ArgumentCaptor<LambdaQueryWrapper<RefundRecord>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(refundMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("audit_time");
    }

    @Test
    @DisplayName("对账跨度 > 31 天：400")
    void reconciliation_rangeTooLong() {
        assertThatThrownBy(() -> service.reconciliation(null, null, "2026-01-01", "2026-02-15"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("跨度");
    }

    @Test
    @DisplayName("应收账龄：仅 enrollment.status=2，按等待时长分段")
    void receivableAging_onlyPendingPayment() {
        Enrollment e1 = new Enrollment();
        e1.setId(1L);
        e1.setStatus(2);
        e1.setCourseId(10L);
        e1.setCreateTime(LocalDateTime.now().minusDays(2));
        Enrollment e2 = new Enrollment();
        e2.setId(2L);
        e2.setStatus(2);
        e2.setCourseId(20L);
        e2.setCreateTime(LocalDateTime.now().minusDays(10));
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(e1, e2));
        Course c1 = new Course();
        c1.setId(10L);
        c1.setPrice(new BigDecimal("2400"));
        Course c2 = new Course();
        c2.setId(20L);
        c2.setPrice(new BigDecimal("3000"));
        when(courseMapper.selectBatchIds(any())).thenReturn(List.of(c1, c2));

        Map<String, Object> result = service.receivableAging();

        assertThat(result.get("totalCount")).isEqualTo(2);
        assertThat(result.get("totalAmount")).isEqualTo(new BigDecimal("5400.00"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> buckets = (List<Map<String, Object>>) result.get("buckets");
        assertThat(buckets.get(0).get("count")).isEqualTo(1L);
        assertThat(buckets.get(0).get("amount")).isEqualTo(new BigDecimal("2400.00"));
        assertThat(buckets.get(2).get("count")).isEqualTo(1L);
        ArgumentCaptor<LambdaQueryWrapper<Enrollment>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(enrollmentMapper).selectList(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).contains("status");
    }

    @Test
    @DisplayName("续费转化：提醒人数/已读/转化率/续费实收")
    void renewalConversion_counts() {
        Notification n1 = notification(1L, 30L, 1, LocalDateTime.now().minusDays(5));
        Notification n2 = notification(2L, 30L, 1, LocalDateTime.now().minusDays(3));
        Notification n3 = notification(3L, 31L, 0, LocalDateTime.now().minusDays(4));
        when(notificationMapper.selectList(any())).thenReturn(List.of(n1, n2, n3));

        LessonAccount a1 = account(30L, 5L, 10L);
        LessonAccount a2 = account(31L, 6L, 10L);
        when(accountMapper.selectBatchIds(any())).thenReturn(List.of(a1, a2));

        PaymentRecord p1 = payment(1, "1000.00", LocalDateTime.now().minusDays(2).toString(), 2, "0");
        p1.setStudentId(5L);
        PaymentRecord p2 = payment(2, "500.00", LocalDateTime.now().minusDays(1).toString(), 2, "0");
        p2.setStudentId(6L);
        when(paymentMapper.selectList(any())).thenReturn(List.of(p1, p2));

        Map<String, Object> result = service.renewalConversion(30);

        assertThat(result.get("reminderCount")).isEqualTo(3);
        assertThat(result.get("remindedStudents")).isEqualTo(2);
        assertThat(result.get("readStudents")).isEqualTo(1);
        assertThat(result.get("convertedStudents")).isEqualTo(2);
        assertThat(result.get("conversionRate")).isEqualTo(new BigDecimal("100.00"));
        assertThat(result.get("convertedAmount")).isEqualTo(new BigDecimal("1500.00"));
    }

    @Test
    @DisplayName("导出：month 必填且格式校验")
    void export_validatesMonth() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> service.exportReconciliation(response, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("month");
        assertThatThrownBy(() -> service.exportReconciliation(response, "2026/11"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("yyyy-MM");
    }

    @Test
    @DisplayName("导出：单月超过 50000 行直接 400，不生成文件")
    void export_rejectsTooManyRows() {
        when(paymentMapper.selectCount(any())).thenReturn(50_001L);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> service.exportReconciliation(response, "2026-11"))
                .isInstanceOf(BusinessException.class).hasMessageContaining("50000");
        verify(paymentMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("导出：流式写入 xlsx，设置 Content-Length 与文件名")
    void export_streamsWorkbook() throws Exception {
        when(paymentMapper.selectCount(any())).thenReturn(1L);
        when(refundMapper.selectCount(any())).thenReturn(0L);
        PaymentRecord p = payment(1, "1000.00", "2026-11-02T10:00:00", 2, "50");
        when(paymentMapper.selectList(any())).thenReturn(List.of(p)).thenReturn(List.of());
        when(refundMapper.selectList(any())).thenReturn(List.of());
        when(studentMapper.selectNamesByIdsIncludeDeleted(any()))
                .thenReturn(List.of(Map.of("id", 5L, "name", "刘小小")));
        when(courseMapper.selectNamesByIdsIncludeDeleted(any()))
                .thenReturn(List.of(Map.of("id", 10L, "name", "钢琴基础")));

        MockHttpServletResponse response = new MockHttpServletResponse();
        service.exportReconciliation(response, "2026-11");

        assertThat(response.getContentType())
                .startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.getHeader("Content-Disposition")).contains("reconciliation");
        assertThat(response.getContentLengthLong()).isGreaterThan(0);
        assertThat(response.getContentAsByteArray().length).isGreaterThan(0);
        verify(operationLogService).log(any(), any());
    }

    private Notification notification(Long id, Long accountId, int read, LocalDateTime time) {
        Notification n = new Notification();
        n.setId(id);
        n.setType("LESSON_EXPIRY");
        n.setRelatedId(accountId);
        n.setIsRead(read);
        n.setCreateTime(time);
        n.setUserId(7L);
        return n;
    }

    private LessonAccount account(Long id, Long studentId, Long courseId) {
        LessonAccount a = new LessonAccount();
        a.setId(id);
        a.setStudentId(studentId);
        a.setCourseId(courseId);
        return a;
    }
}
