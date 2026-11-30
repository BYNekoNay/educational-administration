package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.dto.ApproveAndPayRequest;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentPaymentFacade;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「通过并收款」门面单测：终态幂等、非法状态拒绝、单事务语义、通知与日志隔离。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("报名通过并收款门面")
class EnrollmentPaymentFacadeTest {

    @Mock private EnrollmentService enrollmentService;
    @Mock private FinanceService financeService;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private PaymentRecordMapper paymentRecordMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private ParentNotifyService parentNotifyService;
    @Mock private OperationLogService operationLogService;

    @InjectMocks private EnrollmentPaymentFacade facade;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, PaymentRecord.class);
    }

    @BeforeEach
    void setUp() {
        CurrentUserHolder.set(new LoginUser(2L, "edu", "EDU_ADMIN"));
        Course course = new Course();
        course.setId(10L);
        course.setName("钢琴基础");
        course.setPrice(new BigDecimal("2400.00"));
        course.setTotalLessons(24);
        when(courseMapper.selectById(10L)).thenReturn(course);
        lenient().when(enrollmentMapper.update(any(), any())).thenReturn(1);
        lenient().when(enrollmentMapper.selectById(anyLong())).thenAnswer(inv -> enrollment(inv.getArgument(0), 1));
    }

    @AfterEach
    void tearDown() {
        CurrentUserHolder.clear();
    }

    private Enrollment enrollment(Long id, Integer status) {
        Enrollment e = new Enrollment();
        e.setId(id);
        e.setStudentId(5L);
        e.setParentUserId(7L);
        e.setCourseId(10L);
        e.setStatus(status);
        e.setHoldExpireTime(LocalDateTime.now().plusHours(24));
        return e;
    }

    private void mockPaymentInsert() {
        lenient().doAnswer(inv -> {
            PaymentRecord p = inv.getArgument(0);
            p.setId(88L);
            p.setReceiptNo("RCPT-00000088");
            return p;
        }).when(financeService).createPayment(any(PaymentRecord.class));
    }

    @Test
    @DisplayName("status=3：幂等返回最近一笔缴费，不再审核/收款/通知")
    void alreadyPaidIsIdempotent() {
        when(enrollmentMapper.selectById(99L)).thenReturn(enrollment(99L, 3));
        PaymentRecord last = new PaymentRecord();
        last.setId(66L);
        last.setAmount(new BigDecimal("2400.00"));
        last.setLessonCount(new BigDecimal("24"));
        last.setReceiptNo("RCPT-00000066");
        when(paymentRecordMapper.selectOne(any())).thenReturn(last);

        Map<String, Object> result = facade.approveAndPay(99L, null);

        assertThat(result.get("alreadyPaid")).isEqualTo(true);
        assertThat(result.get("paymentId")).isEqualTo(66L);
        verify(enrollmentService, never()).audit(anyLong(), any(), anyLong(), any());
        verify(financeService, never()).createPayment(any());
        verify(parentNotifyService, never()).notifyEnrollmentPaid(any(), any());
    }

    @Test
    @DisplayName("status=4/5：拒绝收款并返回 409")
    void rejectedOrExpiredIsRejected() {
        when(enrollmentMapper.selectById(11L)).thenReturn(enrollment(11L, 4));
        assertThatThrownBy(() -> facade.approveAndPay(11L, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已驳回或已失效");

        when(enrollmentMapper.selectById(12L)).thenReturn(enrollment(12L, 5));
        assertThatThrownBy(() -> facade.approveAndPay(12L, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已驳回或已失效");
    }

    @Test
    @DisplayName("status=1：先审核通过再收款，清空留位时间并发送完成通知")
    void approveThenPayHappyPath() {
        when(enrollmentMapper.selectById(1L)).thenReturn(enrollment(1L, 1));
        mockPaymentInsert();

        Map<String, Object> result = facade.approveAndPay(1L, new ApproveAndPayRequest());

        verify(enrollmentService).audit(eq(1L), eq(2), eq(2L), any());
        verify(financeService).createPayment(any(PaymentRecord.class));
        verify(enrollmentMapper).update(any(), any());
        verify(parentNotifyService).notifyEnrollmentPaid(any(), any());
        verify(operationLogService).log(eq("报名管理"), any());
        assertThat(result.get("alreadyPaid")).isEqualTo(false);
        assertThat(result.get("amount")).isEqualTo(new BigDecimal("2400.00"));
        assertThat(result.get("lessonCount")).isEqualTo(new BigDecimal("24"));
    }

    @Test
    @DisplayName("收款失败：异常向上抛出，通知不发送（整体回滚由事务负责）")
    void paymentFailureDoesNotNotify() {
        when(enrollmentMapper.selectById(2L)).thenReturn(enrollment(2L, 1));
        when(financeService.createPayment(any())).thenThrow(new BusinessException(409, "班级已满，无法入班"));

        assertThatThrownBy(() -> facade.approveAndPay(2L, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("班级已满");
        verify(parentNotifyService, never()).notifyEnrollmentPaid(any(), any());
    }

    @Test
    @DisplayName("审核失败：不再进入收款")
    void auditFailureStopsBeforePayment() {
        when(enrollmentMapper.selectById(3L)).thenReturn(enrollment(3L, 1));
        when(enrollmentService.audit(anyLong(), any(), anyLong(), any()))
                .thenThrow(new BusinessException(409, "报名状态已变更"));

        assertThatThrownBy(() -> facade.approveAndPay(3L, null)).isInstanceOf(BusinessException.class);
        verify(financeService, never()).createPayment(any());
    }

    @Test
    @DisplayName("操作日志异常不影响主业务")
    void logFailureIsIsolated() {
        when(enrollmentMapper.selectById(4L)).thenReturn(enrollment(4L, 2));
        mockPaymentInsert();
        org.mockito.Mockito.doThrow(new RuntimeException("log down"))
                .when(operationLogService).log(any(), any());

        Map<String, Object> result = facade.approveAndPay(4L, null);

        assertThat(result.get("paymentId")).isEqualTo(88L);
    }

    @Test
    @DisplayName("显式金额/课时优先于课程默认值")
    void explicitAmountWins() {
        when(enrollmentMapper.selectById(5L)).thenReturn(enrollment(5L, 2));
        mockPaymentInsert();
        ApproveAndPayRequest req = new ApproveAndPayRequest();
        req.setAmount(new BigDecimal("1800.00"));
        req.setLessonCount(new BigDecimal("12"));

        Map<String, Object> result = facade.approveAndPay(5L, req);

        assertThat(result.get("amount")).isEqualTo(new BigDecimal("1800.00"));
        assertThat(result.get("lessonCount")).isEqualTo(new BigDecimal("12"));
    }
}
