package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalRequest;
import com.pzhu.eduadmin.modules.finance.dto.ParentRenewalResult;
import com.pzhu.eduadmin.modules.finance.dto.PaymentReceiptVO;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;
import com.pzhu.eduadmin.modules.finance.entity.PromotionRedemption;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.CoursePackageMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceServiceImpl;
import com.pzhu.eduadmin.modules.finance.service.PricingServiceImpl;
import com.pzhu.eduadmin.modules.statistics.entity.Organization;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V23 计价落库链路单元测试：bizNo 幂等、金额重算校验、优惠核销防超发、
 * 课时账户 version CAS、折后退费撤销核销、收据优惠明细。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("套餐与优惠券落库链路")
class PricingPaymentTest {

    @Mock private PaymentRecordMapper paymentMapper;
    @Mock private RefundRecordMapper refundMapper;
    @Mock private LessonAccountMapper accountMapper;
    @Mock private LessonFlowMapper flowMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private CourseMapper courseMapper;
    @Mock private OperationLogService operationLogService;
    @Mock private EntityNameResolver nameResolver;
    @Mock private StudentMapper studentMapper;
    @Mock private UserMapper userMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private StatisticsService statisticsService;
    @Mock private CoursePackageMapper packageMapper;
    @Mock private PromotionMapper promotionMapper;
    @Mock private PromotionRedemptionMapper redemptionMapper;
    @Mock private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;

    private FinanceServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, PaymentRecord.class);
        TableInfoHelper.initTableInfo(asst, LessonAccount.class);
        TableInfoHelper.initTableInfo(asst, LessonFlow.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, Course.class);
        TableInfoHelper.initTableInfo(asst, CoursePackage.class);
        TableInfoHelper.initTableInfo(asst, Promotion.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, RefundRecord.class);
    }

    @BeforeEach
    void setUp() {
        PricingServiceImpl pricing = new PricingServiceImpl(courseMapper, packageMapper,
                promotionMapper, redemptionMapper, operationLogService);
        service = new FinanceServiceImpl(paymentMapper, refundMapper, accountMapper, flowMapper,
                enrollmentMapper, classGroupMapper, classStudentMapper, courseMapper,
                operationLogService, nameResolver, studentMapper, userMapper,
                parentStudentMapper, statisticsService, pricing, packageMapper,
                promotionMapper, redemptionMapper, sysConfigService);
        lenient().when(sysConfigService.getInt(org.mockito.ArgumentMatchers.eq("lesson_account.default_valid_years"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(1);

        Course course = new Course();
        course.setId(10L);
        course.setName("少儿美术启蒙班");
        course.setPrice(new BigDecimal("2400.00"));
        course.setTotalLessons(24);
        course.setStatus(1);
        lenient().when(courseMapper.selectById(10L)).thenReturn(course);

        Enrollment enrollment = new Enrollment();
        enrollment.setId(5L);
        enrollment.setStudentId(5L);
        enrollment.setCourseId(10L);
        enrollment.setStatus(3);
        enrollment.setClassId(null);
        lenient().when(enrollmentMapper.selectById(5L)).thenReturn(enrollment);
        lenient().when(enrollmentMapper.selectList(any())).thenReturn(List.of(enrollment));
        lenient().when(enrollmentMapper.update(any(), any())).thenReturn(1);
        lenient().when(enrollmentMapper.selectCourseIdById(5L)).thenReturn(10L);

        lenient().doAnswer(inv -> {
            PaymentRecord p = inv.getArgument(0);
            p.setId(88L);
            return 1;
        }).when(paymentMapper).insert(any(PaymentRecord.class));
        lenient().when(paymentMapper.update(any(), any())).thenReturn(1);
        lenient().when(flowMapper.insert(any(LessonFlow.class))).thenReturn(1);
        lenient().when(nameResolver.getStudentName(anyLong())).thenReturn("刘小小");
        lenient().when(nameResolver.getCourseName(anyLong())).thenReturn("少儿美术启蒙班");
        lenient().when(parentStudentMapper.selectCount(any())).thenReturn(1L);
    }

    private LessonAccount account(String remaining, String total) {
        LessonAccount a = new LessonAccount();
        a.setId(30L);
        a.setStudentId(5L);
        a.setCourseId(10L);
        a.setTotalLessons(new BigDecimal(total));
        a.setRemainingLessons(new BigDecimal(remaining));
        a.setVersion(0);
        return a;
    }

    private CoursePackage pkg() {
        CoursePackage p = new CoursePackage();
        p.setId(2L);
        p.setCourseId(10L);
        p.setName("24 课时标准包");
        p.setLessonCount(new BigDecimal("24"));
        p.setPrice(new BigDecimal("2200.00"));
        p.setGiftLessons(new BigDecimal("2"));
        p.setStatus(1);
        return p;
    }

    private Promotion promotion(int type) {
        Promotion p = new Promotion();
        p.setId(1L);
        p.setCode("WELCOME50");
        p.setName("新生满减 50 元");
        p.setType(type);
        p.setDiscountAmount(new BigDecimal("50.00"));
        p.setMinAmount(new BigDecimal("300.00"));
        p.setValidFrom(LocalDateTime.now().minusDays(1));
        p.setValidTo(LocalDateTime.now().plusDays(30));
        p.setPerStudentLimit(1);
        p.setUsedCount(0);
        p.setStatus(1);
        p.setQuotaReturnOnRefund(0);
        return p;
    }

    private PaymentRecord paymentRequest() {
        PaymentRecord r = new PaymentRecord();
        r.setEnrollmentId(5L);
        r.setLessonCount(new BigDecimal("24"));
        r.setAmount(new BigDecimal("2400.00"));
        r.setPayType(2);
        r.setPayTime(LocalDateTime.now());
        r.setPayCategory(2);
        return r;
    }

    private Organization org() {
        Organization o = new Organization();
        o.setOrgName("知行艺术培训中心");
        o.setCampus("本部校区");
        return o;
    }

    // ==================== 幂等 / 重算 ====================

    @Test
    @DisplayName("bizNo 幂等：已存在缴费直接返回，不重复入账")
    void createPayment_bizNoIdempotent() {
        PaymentRecord existing = new PaymentRecord();
        existing.setId(77L);
        existing.setStudentId(5L);
        existing.setCourseId(10L);
        existing.setBizNo("biz-1");
        existing.setLessonCount(new BigDecimal("10"));
        existing.setAmount(new BigDecimal("1000.00"));
        when(paymentMapper.selectOne(any())).thenReturn(existing);

        PaymentRecord req = paymentRequest();
        req.setBizNo("biz-1");
        PaymentRecord result = service.createPayment(req);

        assertThat(result.getId()).isEqualTo(77L);
        verify(paymentMapper, never()).insert(any(PaymentRecord.class));
        verify(accountMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("前端金额与计价引擎不一致：409 且不落库")
    void createPayment_amountMismatch() {
        when(packageMapper.selectById(2L)).thenReturn(pkg());
        PaymentRecord req = paymentRequest();
        req.setPackageId(2L);
        req.setAmount(new BigDecimal("1.00"));

        assertThatThrownBy(() -> service.createPayment(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("计价引擎不一致");
        verify(paymentMapper, never()).insert(any(PaymentRecord.class));
    }

    // ==================== 套餐 + 券 ====================

    @Test
    @DisplayName("套餐 + 满减券：lesson_count 含赠课、金额为实付、核销记录落库")
    void createPayment_packageAndPromotion() {
        when(packageMapper.selectById(2L)).thenReturn(pkg());
        Promotion p = promotion(1);
        when(promotionMapper.selectOne(any())).thenReturn(p);
        when(redemptionMapper.countActiveByStudent(1L, 5L)).thenReturn(0L);
        when(promotionMapper.selectByIdForUpdate(1L)).thenReturn(p);
        when(promotionMapper.incrementUsedCount(1L)).thenReturn(1);
        when(redemptionMapper.insert(any(PromotionRedemption.class))).thenReturn(1);
        when(accountMapper.selectOne(any())).thenReturn(account("3", "24"));
        when(accountMapper.update(any(), any())).thenReturn(1);

        PaymentRecord req = paymentRequest();
        req.setPackageId(2L);
        req.setPromotionCode("WELCOME50");
        req.setLessonCount(new BigDecimal("24"));
        req.setAmount(new BigDecimal("2150.00"));

        PaymentRecord result = service.createPayment(req);

        assertThat(result.getOriginalAmount()).isEqualByComparingTo("2400.00");
        assertThat(result.getDiscountAmount()).isEqualByComparingTo("250.00");
        assertThat(result.getBonusLessons()).isEqualByComparingTo("2");
        assertThat(result.getLessonCount()).isEqualByComparingTo("26");
        assertThat(result.getAmount()).isEqualByComparingTo("2150.00");
        assertThat(result.getPackageId()).isEqualTo(2L);
        assertThat(result.getPromotionId()).isEqualTo(1L);
        // 2150 / 26 = 82.6923... → 2 位 82.69
        assertThat(result.getUnitPrice()).isEqualByComparingTo("82.69");

        ArgumentCaptor<PromotionRedemption> captor =
                ArgumentCaptor.forClass(PromotionRedemption.class);
        verify(redemptionMapper).insert(captor.capture());
        PromotionRedemption redemption = captor.getValue();
        assertThat(redemption.getPromotionCode()).isEqualTo("WELCOME50");
        assertThat(redemption.getDiscountAmount()).isEqualByComparingTo("50.00");
        assertThat(redemption.getBonusLessons()).isEqualByComparingTo("0");
        assertThat(redemption.getStatus()).isEqualTo(1);
        assertThat(redemption.getPaymentRecordId()).isEqualTo(88L);
        verify(promotionMapper).incrementUsedCount(1L);
    }

    @Test
    @DisplayName("券配额条件更新 affected=0：409，核销记录不落库")
    void createPayment_couponQuotaExhausted() {
        when(packageMapper.selectById(2L)).thenReturn(pkg());
        Promotion p = promotion(1);
        when(promotionMapper.selectOne(any())).thenReturn(p);
        when(redemptionMapper.countActiveByStudent(1L, 5L)).thenReturn(0L);
        when(promotionMapper.selectByIdForUpdate(1L)).thenReturn(p);
        when(promotionMapper.incrementUsedCount(1L)).thenReturn(0);
        when(accountMapper.selectOne(any())).thenReturn(account("3", "24"));
        when(accountMapper.update(any(), any())).thenReturn(1);

        PaymentRecord req = paymentRequest();
        req.setPackageId(2L);
        req.setPromotionCode("WELCOME50");
        req.setAmount(new BigDecimal("2150.00"));

        assertThatThrownBy(() -> service.createPayment(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不可用或已领完");
        verify(redemptionMapper, never()).insert(any(PromotionRedemption.class));
    }

    @Test
    @DisplayName("每生限领：已达上限时计价阶段即 409")
    void createPayment_perStudentLimit() {
        Promotion p = promotion(1);
        when(promotionMapper.selectOne(any())).thenReturn(p);
        when(redemptionMapper.countActiveByStudent(1L, 5L)).thenReturn(1L);

        PaymentRecord req = paymentRequest();
        req.setPromotionCode("WELCOME50");

        assertThatThrownBy(() -> service.createPayment(req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("领取次数");
        verify(paymentMapper, never()).insert(any(PaymentRecord.class));
    }

    @Test
    @DisplayName("课时账户 version CAS 失败：409，不写流水")
    void createPayment_accountVersionConflict() {
        when(accountMapper.selectOne(any())).thenReturn(account("3", "24"));
        when(accountMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.createPayment(paymentRequest()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("课时账户更新冲突");
        verify(flowMapper, never()).insert(any(LessonFlow.class));
    }

    // ==================== 退费撤销核销 ====================

    private RefundRecord refundRecord(String lessonCount) {
        RefundRecord r = new RefundRecord();
        r.setId(1L);
        r.setStatus(1);
        r.setEnrollmentId(5L);
        r.setStudentId(5L);
        r.setApplicantId(2L);
        r.setPaymentRecordId(88L);
        r.setLessonCount(new BigDecimal(lessonCount));
        return r;
    }

    private void stubRefundBasics(RefundRecord record, String remaining, String total) {
        when(refundMapper.selectById(1L)).thenReturn(record);
        when(refundMapper.update(any(), any())).thenReturn(1);
        when(paymentMapper.sumByEnrollmentId(5L)).thenReturn(new BigDecimal("2200.00"));
        when(paymentMapper.sumLessonCountByEnrollmentId(5L)).thenReturn(new BigDecimal("26"));
        when(refundMapper.sumApprovedByEnrollmentId(5L)).thenReturn(BigDecimal.ZERO);
        when(accountMapper.selectOne(any())).thenReturn(account(remaining, total));
        when(accountMapper.updateById(any(LessonAccount.class))).thenReturn(1);
        when(flowMapper.insert(any(LessonFlow.class))).thenReturn(1);
    }

    @Test
    @DisplayName("退费通过：核销置撤销，默认不回退券配额")
    void refund_revokesRedemptionWithoutQuotaReturn() {
        // INC-160：撤销优惠核销/终止合同只在「课时退干净」时触发，故场景改为全额退费（lessonCount = 剩余课时）。
        RefundRecord record = refundRecord("10");
        stubRefundBasics(record, "10", "20");
        PromotionRedemption redemption = new PromotionRedemption();
        redemption.setId(9L);
        redemption.setPromotionId(1L);
        redemption.setPaymentRecordId(88L);
        redemption.setStatus(1);
        when(redemptionMapper.selectActiveByPaymentId(88L)).thenReturn(redemption);
        when(redemptionMapper.revokeByPaymentId(88L, "退费撤销")).thenReturn(1);
        Promotion p = promotion(1);
        p.setQuotaReturnOnRefund(0);
        when(promotionMapper.selectById(1L)).thenReturn(p);

        RefundRecord result = service.auditRefund(1L, 2, 4L, new BigDecimal("600.00"));

        assertThat(result.getStatus()).isEqualTo(2);
        verify(redemptionMapper).revokeByPaymentId(88L, "退费撤销");
        verify(promotionMapper, never()).decrementUsedCount(any());
    }

    @Test
    @DisplayName("退费通过且课时完全未消耗 + 券配置回退：used_count 回退")
    void refund_untouchedLessonsReturnsQuota() {
        // INC-160：课时完全未消耗 → 本次退费即退干净，才允许回退券配额。
        RefundRecord record = refundRecord("20");
        stubRefundBasics(record, "20", "20");
        PromotionRedemption redemption = new PromotionRedemption();
        redemption.setId(9L);
        redemption.setPromotionId(1L);
        redemption.setPaymentRecordId(88L);
        redemption.setStatus(1);
        when(redemptionMapper.selectActiveByPaymentId(88L)).thenReturn(redemption);
        when(redemptionMapper.revokeByPaymentId(88L, "退费撤销")).thenReturn(1);
        Promotion p = promotion(1);
        p.setQuotaReturnOnRefund(1);
        when(promotionMapper.selectById(1L)).thenReturn(p);
        when(promotionMapper.decrementUsedCount(1L)).thenReturn(1);

        service.auditRefund(1L, 2, 4L, new BigDecimal("600.00"));

        verify(promotionMapper).decrementUsedCount(1L);
    }

    // ==================== 收据 / 家长续费 ====================

    @Test
    @DisplayName("收据：返回原价/优惠/赠课/套餐名/券名，单价=实付÷授予课时")
    void receipt_withDiscountDetails() {
        PaymentRecord record = new PaymentRecord();
        record.setId(88L);
        record.setStudentId(5L);
        record.setCourseId(10L);
        record.setLessonCount(new BigDecimal("26"));
        record.setAmount(new BigDecimal("2150.00"));
        record.setOriginalAmount(new BigDecimal("2400.00"));
        record.setDiscountAmount(new BigDecimal("250.00"));
        record.setBonusLessons(new BigDecimal("2"));
        record.setPackageId(2L);
        record.setPromotionId(1L);
        record.setPayType(2);
        record.setPayCategory(2);
        record.setPayTime(LocalDateTime.now());
        record.setReceiptNo("RCPT-00000088");
        when(paymentMapper.selectById(88L)).thenReturn(record);
        when(refundMapper.selectCount(any())).thenReturn(0L);
        when(packageMapper.selectById(2L)).thenReturn(pkg());
        Promotion p = promotion(1);
        when(promotionMapper.selectById(1L)).thenReturn(p);
        when(statisticsService.getOrganization()).thenReturn(org());

        PaymentReceiptVO vo = service.getPaymentReceipt(88L);

        assertThat(vo.getOriginalAmount()).isEqualByComparingTo("2400.00");
        assertThat(vo.getDiscountAmount()).isEqualByComparingTo("250.00");
        assertThat(vo.getBonusLessons()).isEqualByComparingTo("2");
        assertThat(vo.getPackageName()).isEqualTo("24 课时标准包");
        assertThat(vo.getPromotionName()).isEqualTo("新生满减 50 元");
        assertThat(vo.getUnitPrice()).isEqualByComparingTo("82.69");
    }

    @Test
    @DisplayName("家长续费选套餐：金额由计价引擎推导（2200），授予 26 课时")
    void parentRenewal_package() {
        when(packageMapper.selectById(2L)).thenReturn(pkg());
        when(accountMapper.selectOne(any()))
                .thenReturn(account("3", "24"))
                .thenReturn(account("3", "24"))
                .thenReturn(account("27", "48"));
        when(accountMapper.update(any(), any())).thenReturn(1);

        ParentRenewalRequest request = new ParentRenewalRequest();
        request.setStudentId(5L);
        request.setCourseId(10L);
        request.setPackageId(2L);
        request.setPayMethod("WECHAT");
        request.setBizNo("biz-parent-1");

        ParentRenewalResult result = service.parentRenewal(7L, request);

        assertThat(result.getAmount()).isEqualByComparingTo("2200.00");
        assertThat(result.getPaymentId()).isEqualTo(88L);
        ArgumentCaptor<PaymentRecord> captor = ArgumentCaptor.forClass(PaymentRecord.class);
        verify(paymentMapper).insert(captor.capture());
        assertThat(captor.getValue().getLessonCount()).isEqualByComparingTo("26");
        assertThat(captor.getValue().getAmount()).isEqualByComparingTo("2200.00");
        assertThat(captor.getValue().getBonusLessons()).isEqualByComparingTo("2");
        assertThat(captor.getValue().getBizNo()).isEqualTo("biz-parent-1");
    }
}
