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
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.LessonFlow;
import com.pzhu.eduadmin.modules.finance.entity.PaymentRecord;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.finance.mapper.LessonFlowMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PaymentRecordMapper;
import com.pzhu.eduadmin.modules.finance.mapper.RefundRecordMapper;
import com.pzhu.eduadmin.modules.finance.service.FinanceServiceImpl;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 家长一键续费 + 电子收据单元测试（1C）。
 * 覆盖：绑定越权、非法课时数、后端独立计价、入账复用、收据归属/未支付/作废。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("家长一键续费与电子收据")
class ParentRenewalAndReceiptTest {

    @Mock private PaymentRecordMapper paymentRecordMapper;
    @Mock private RefundRecordMapper refundRecordMapper;
    @Mock private LessonAccountMapper lessonAccountMapper;
    @Mock private LessonFlowMapper lessonFlowMapper;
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
    @Mock private com.pzhu.eduadmin.modules.finance.service.PricingService pricingService;
    @Mock private com.pzhu.eduadmin.modules.finance.mapper.CoursePackageMapper coursePackageMapper;
    @Mock private com.pzhu.eduadmin.modules.finance.mapper.PromotionMapper promotionMapper;
    @Mock private com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper promotionRedemptionMapper;
    @Mock private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;

    private FinanceServiceImpl service;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, PaymentRecord.class);
        TableInfoHelper.initTableInfo(asst, LessonAccount.class);
        TableInfoHelper.initTableInfo(asst, LessonFlow.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, RefundRecord.class);
        TableInfoHelper.initTableInfo(asst, Course.class);
    }

    @BeforeEach
    void setUp() {
        service = new FinanceServiceImpl(paymentRecordMapper, refundRecordMapper,
                lessonAccountMapper, lessonFlowMapper, enrollmentMapper, classGroupMapper,
                classStudentMapper, courseMapper, operationLogService, nameResolver,
                studentMapper, userMapper, parentStudentMapper, statisticsService,
                pricingService, coursePackageMapper, promotionMapper, promotionRedemptionMapper, sysConfigService);
        lenient().when(sysConfigService.getInt(org.mockito.ArgumentMatchers.eq("lesson_account.default_valid_years"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(1);
        // 绑定：家长 7 ↔ 学员 5
        lenient().when(parentStudentMapper.selectCount(any())).thenReturn(1L);
        // 课程：整包价 2400 元 / 24 课时 → 单价 100 元/课时
        Course course = new Course();
        course.setId(10L);
        course.setName("钢琴基础");
        course.setPrice(new BigDecimal("2400.00"));
        course.setTotalLessons(24);
        course.setStatus(1);
        lenient().when(courseMapper.selectById(10L)).thenReturn(course);
        lenient().when(statisticsService.getOrganization()).thenReturn(org("知行艺术培训中心"));
        lenient().when(nameResolver.getStudentName(5L)).thenReturn("刘小小");
        lenient().when(nameResolver.getCourseName(10L)).thenReturn("钢琴基础");
        // 有效报名（已完成）
        Enrollment enrollment = new Enrollment();
        enrollment.setId(5L);
        enrollment.setStudentId(5L);
        enrollment.setCourseId(10L);
        enrollment.setStatus(3);
        enrollment.setClassId(null); // 走过班级座位段
        lenient().when(enrollmentMapper.selectById(5L)).thenReturn(enrollment);
        lenient().when(enrollmentMapper.selectList(any())).thenReturn(List.of(enrollment));
        lenient().when(enrollmentMapper.update(any(), any())).thenReturn(1);
        // 缴费 insert 回填主键（MP 真实行为），触发 RCPT- 回填
        lenient().doAnswer(inv -> {
            PaymentRecord p = inv.getArgument(0);
            p.setId(88L);
            return 1;
        }).when(paymentRecordMapper).insert(any(PaymentRecord.class));
        lenient().when(paymentRecordMapper.update(any(), any())).thenReturn(1);
    }

    private LessonAccount account(BigDecimal remaining) {
        LessonAccount a = new LessonAccount();
        a.setId(30L);
        a.setStudentId(5L);
        a.setCourseId(10L);
        a.setTotalLessons(new BigDecimal("24.00"));
        a.setRemainingLessons(remaining);
        a.setVersion(0);
        return a;
    }

    private Organization org(String name) {
        Organization o = new Organization();
        o.setOrgName(name);
        o.setCampus("本部校区");
        o.setContactPhone("0812-8888888");
        o.setAddress("攀枝花学院");
        return o;
    }

    private ParentRenewalRequest request(Integer lessons) {
        ParentRenewalRequest r = new ParentRenewalRequest();
        r.setStudentId(5L);
        r.setCourseId(10L);
        r.setLessons(lessons);
        r.setBizNo("renew-biz-" + lessons);
        r.setPayMethod("WECHAT");
        return r;
    }

    // ==================== 一键续费 ====================

    @Test
    @DisplayName("一键续费成功：后端计价 100元×10=1000.00，入账/流水/收据编号齐备")
    void parentRenewal_success() {
        LessonAccount before = account(new BigDecimal("3.00"));
        LessonAccount after = account(new BigDecimal("13.00"));
        when(lessonAccountMapper.selectOne(any()))
                .thenReturn(before).thenReturn(before).thenReturn(after);
        when(lessonAccountMapper.update(any(), any())).thenReturn(1);

        ParentRenewalResult result = service.parentRenewal(7L, request(10));

        // 金额由后端从课程单价推导（2400/24=100，100×10=1000.00），绝不来自前端
        assertThat(result.getAmount()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(result.getPaymentId()).isEqualTo(88L);
        assertThat(result.getReceiptNo()).isEqualTo("RCPT-00000088");
        assertThat(result.getRemainingLessons()).isEqualByComparingTo(new BigDecimal("13.00"));
        assertThat(result.getCourseName()).isEqualTo("钢琴基础");
        // 入账与流水落库
        org.mockito.Mockito.verify(lessonFlowMapper).insert(any(LessonFlow.class));
        org.mockito.ArgumentCaptor<PaymentRecord> captor =
                org.mockito.ArgumentCaptor.forClass(PaymentRecord.class);
        org.mockito.Mockito.verify(paymentRecordMapper).insert(captor.capture());
        assertThat(captor.getValue().getPayCategory()).isEqualTo(2);
        assertThat(captor.getValue().getOperatorRole()).isEqualTo("PARENT");
        assertThat(captor.getValue().getPayType()).isEqualTo(2);
    }

    @Test
    @DisplayName("非绑定学员续费：403")
    void parentRenewal_bindingFail() {
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.parentRenewal(99L, request(10)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("绑定关系");
    }

    @Test
    @DisplayName("非法课时数（0 / 201）：400")
    void parentRenewal_invalidLessons() {
        assertThatThrownBy(() -> service.parentRenewal(7L, request(0)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1~200");
        assertThatThrownBy(() -> service.parentRenewal(7L, request(201)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("1~200");
    }

    @Test
    @DisplayName("V52：缺少幂等流水号直接拒绝，避免续费双击双倍入账")
    void parentRenewal_missingBizNoRejected() {
        ParentRenewalRequest req = request(10);
        req.setBizNo(" ");

        assertThatThrownBy(() -> service.parentRenewal(7L, req))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("流水号不能为空");
        org.mockito.Mockito.verify(paymentRecordMapper, org.mockito.Mockito.never())
                .insert(any(PaymentRecord.class));
    }

    @Test
    @DisplayName("V52：同一 bizNo 重复续费幂等返回原缴费记录，不重复入账")
    void parentRenewal_sameBizNoReturnsExisting() {
        PaymentRecord existing = new PaymentRecord();
        existing.setId(77L);
        existing.setStudentId(5L);
        existing.setCourseId(10L);
        existing.setLessonCount(new BigDecimal("10.00"));
        existing.setAmount(new BigDecimal("1000.00"));
        existing.setReceiptNo("RCPT-00000077");
        existing.setBizNo("renew-biz-10");
        when(paymentRecordMapper.selectOne(any())).thenReturn(existing);
        LessonAccount before = account(new BigDecimal("3.00"));
        when(lessonAccountMapper.selectOne(any())).thenReturn(before);

        ParentRenewalResult result = service.parentRenewal(7L, request(10));

        assertThat(result.getPaymentId()).isEqualTo(77L);
        assertThat(result.getReceiptNo()).isEqualTo("RCPT-00000077");
        assertThat(result.getAmount()).isEqualByComparingTo("1000.00");
        org.mockito.Mockito.verify(paymentRecordMapper, org.mockito.Mockito.never())
                .insert(any(PaymentRecord.class));
        org.mockito.Mockito.verify(lessonFlowMapper, org.mockito.Mockito.never())
                .insert(any(LessonFlow.class));
    }

    @Test
    @DisplayName("无课时账户且无有效报名：409")
    void parentRenewal_noAccountNoEnrollment() {
        when(lessonAccountMapper.selectOne(any())).thenReturn(null);
        when(enrollmentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.parentRenewal(7L, request(10)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无课时账户且无有效报名");
    }

    @Test
    @DisplayName("课程价格配置异常（价格为 0）：409，不产生任何缴费")
    void parentRenewal_priceMisconfigured() {
        Course bad = new Course();
        bad.setId(10L);
        bad.setPrice(BigDecimal.ZERO);
        bad.setTotalLessons(24);
        bad.setStatus(1);
        when(courseMapper.selectById(10L)).thenReturn(bad);

        assertThatThrownBy(() -> service.parentRenewal(7L, request(10)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("价格配置异常");
        org.mockito.Mockito.verify(paymentRecordMapper, org.mockito.Mockito.never())
                .insert(any(PaymentRecord.class));
    }

    // ==================== 电子收据 ====================

    private PaymentRecord paidRecord() {
        PaymentRecord p = new PaymentRecord();
        p.setId(88L);
        p.setStudentId(5L);
        p.setCourseId(10L);
        p.setLessonCount(new BigDecimal("10.00"));
        p.setAmount(new BigDecimal("1000.00"));
        p.setPayType(2);
        p.setReceiptNo("RCPT-00000088");
        p.setPayCategory(2);
        p.setPayTime(LocalDateTime.of(2026, 11, 30, 10, 0));
        return p;
    }

    @Test
    @DisplayName("收据（管理端）：机构信息/明细/单价/状态齐备")
    void receipt_valid() {
        when(paymentRecordMapper.selectById(88L)).thenReturn(paidRecord());
        when(refundRecordMapper.selectCount(any())).thenReturn(0L);

        PaymentReceiptVO vo = service.getPaymentReceipt(88L);

        assertThat(vo.getReceiptNo()).isEqualTo("RCPT-00000088");
        assertThat(vo.getOrgName()).isEqualTo("知行艺术培训中心");
        assertThat(vo.getStudentName()).isEqualTo("刘小小");
        assertThat(vo.getCourseName()).isEqualTo("钢琴基础");
        assertThat(vo.getPayCategoryText()).isEqualTo("续费");
        // 单价 = 1000.00 / 10 = 100.00（实收口径）
        assertThat(vo.getUnitPrice()).isEqualByComparingTo(new BigDecimal("100.00"));
        assertThat(vo.getStatus()).isEqualTo("VALID");
    }

    @Test
    @DisplayName("收据（家长端）：非绑定家长越权 403")
    void receipt_parentForbidden() {
        when(paymentRecordMapper.selectById(88L)).thenReturn(paidRecord());
        when(parentStudentMapper.selectCount(any())).thenReturn(0L);

        assertThatThrownBy(() -> service.getParentPaymentReceipt(99L, 88L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权查看");
    }

    @Test
    @DisplayName("未支付记录禁止开具收据：400")
    void receipt_notPaidRejected() {
        PaymentRecord unpaid = paidRecord();
        unpaid.setPayTime(null);
        when(paymentRecordMapper.selectById(88L)).thenReturn(unpaid);

        assertThatThrownBy(() -> service.getPaymentReceipt(88L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未支付");
    }

    @Test
    @DisplayName("关联退费已通过 → 收据作废（INVALID）")
    void receipt_voidedAfterRefund() {
        when(paymentRecordMapper.selectById(88L)).thenReturn(paidRecord());
        when(refundRecordMapper.selectCount(any())).thenReturn(1L);

        PaymentReceiptVO vo = service.getParentPaymentReceipt(7L, 88L);
        assertThat(vo.getStatus()).isEqualTo("INVALID");
    }

    @Test
    @DisplayName("缴费记录不存在：404")
    void receipt_notFound() {
        when(paymentRecordMapper.selectById(88L)).thenReturn(null);

        assertThatThrownBy(() -> service.getPaymentReceipt(88L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不存在");
    }
}
