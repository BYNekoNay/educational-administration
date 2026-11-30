package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;
import com.pzhu.eduadmin.modules.finance.mapper.CoursePackageMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper;
import com.pzhu.eduadmin.modules.finance.service.PricingServiceImpl;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** 统一计价引擎（V23）单元测试：线性/阶梯包/满减/折扣/赠课/叠加。 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("统一计价引擎")
class PricingServiceTest {

    @Mock private CourseMapper courseMapper;
    @Mock private CoursePackageMapper coursePackageMapper;
    @Mock private PromotionMapper promotionMapper;
    @Mock private PromotionRedemptionMapper promotionRedemptionMapper;
    @Mock private OperationLogService operationLogService;

    private PricingServiceImpl pricingService;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, Course.class);
        TableInfoHelper.initTableInfo(asst, CoursePackage.class);
        TableInfoHelper.initTableInfo(asst, Promotion.class);
    }

    @BeforeEach
    void setUp() {
        pricingService = new PricingServiceImpl(courseMapper, coursePackageMapper,
                promotionMapper, promotionRedemptionMapper, operationLogService);
        // 课程：2400 元 / 24 课时 → 单价 100 元/课时
        Course course = new Course();
        course.setId(1L);
        course.setName("少儿美术启蒙班");
        course.setPrice(new BigDecimal("2400.00"));
        course.setTotalLessons(24);
        course.setStatus(1);
        lenient().when(courseMapper.selectById(1L)).thenReturn(course);
        lenient().when(promotionRedemptionMapper.countActiveByStudent(any(), any())).thenReturn(0L);
    }

    private CoursePackage pkg() {
        CoursePackage p = new CoursePackage();
        p.setId(2L);
        p.setCourseId(1L);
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
        p.setCode("PROMO");
        p.setName("测试券");
        p.setType(type);
        p.setMinAmount(new BigDecimal("300.00"));
        p.setValidFrom(LocalDateTime.now().minusDays(1));
        p.setValidTo(LocalDateTime.now().plusDays(30));
        p.setPerStudentLimit(1);
        p.setUsedCount(0);
        p.setStatus(1);
        p.setQuotaReturnOnRefund(0);
        return p;
    }

    @Test
    @DisplayName("线性计价：100 元/课时 × 10 = 1000.00")
    void quote_linear() {
        PricingQuoteVO q = pricingService.quote(1L, null, null, 10, null);

        assertThat(q.getOriginalAmount()).isEqualByComparingTo("1000.00");
        assertThat(q.getPackageDiscount()).isEqualByComparingTo("0");
        assertThat(q.getPromotionDiscount()).isEqualByComparingTo("0");
        assertThat(q.getBonusLessons()).isEqualByComparingTo("0");
        assertThat(q.getTotalLessons()).isEqualByComparingTo("10");
        assertThat(q.getPayable()).isEqualByComparingTo("1000.00");
        assertThat(q.getUnitPrice()).isEqualByComparingTo("100.0000");
        assertThat(q.getPackageId()).isNull();
    }

    @Test
    @DisplayName("阶梯课时包：原价 2400，套餐价 2200，套餐赠 2 课时")
    void quote_package() {
        when(coursePackageMapper.selectById(2L)).thenReturn(pkg());

        PricingQuoteVO q = pricingService.quote(1L, 2L, null, null, null);

        assertThat(q.getOriginalAmount()).isEqualByComparingTo("2400.00");
        assertThat(q.getPackageDiscount()).isEqualByComparingTo("200.00");
        assertThat(q.getPayable()).isEqualByComparingTo("2200.00");
        assertThat(q.getBonusLessons()).isEqualByComparingTo("2");
        assertThat(q.getTotalLessons()).isEqualByComparingTo("26");
        // 2200 / 26 = 84.615384... → 4 位 HALF_UP
        assertThat(q.getUnitPrice()).isEqualByComparingTo("84.6154");
        assertThat(q.getPackageName()).isEqualTo("24 课时标准包");
    }

    @Test
    @DisplayName("满减券：1000 元订单减 50 → 实付 950")
    void quote_fullReduction() {
        Promotion p = promotion(1);
        p.setDiscountAmount(new BigDecimal("50.00"));
        when(promotionMapper.selectOne(any())).thenReturn(p);

        PricingQuoteVO q = pricingService.quote(1L, null, "PROMO", 10, 5L);

        assertThat(q.getPromotionDiscount()).isEqualByComparingTo("50.00");
        assertThat(q.getPayable()).isEqualByComparingTo("950.00");
        assertThat(q.getPromotionName()).isEqualTo("测试券");
    }

    @Test
    @DisplayName("折扣券：1000 元订单 85 折 → 实付 850")
    void quote_discount() {
        Promotion p = promotion(2);
        p.setDiscountRate(new BigDecimal("0.85"));
        when(promotionMapper.selectOne(any())).thenReturn(p);

        PricingQuoteVO q = pricingService.quote(1L, null, "PROMO", 10, 5L);

        assertThat(q.getPromotionDiscount()).isEqualByComparingTo("150.00");
        assertThat(q.getPayable()).isEqualByComparingTo("850.00");
    }

    @Test
    @DisplayName("赠课券：金额不变，授予总课时 +2")
    void quote_bonusLessons() {
        Promotion p = promotion(3);
        p.setBonusLessons(new BigDecimal("2"));
        when(promotionMapper.selectOne(any())).thenReturn(p);

        PricingQuoteVO q = pricingService.quote(1L, null, "PROMO", 10, 5L);

        assertThat(q.getPayable()).isEqualByComparingTo("1000.00");
        assertThat(q.getPromotionDiscount()).isEqualByComparingTo("0");
        assertThat(q.getBonusLessons()).isEqualByComparingTo("2");
        assertThat(q.getTotalLessons()).isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("套餐 + 满减叠加：2200 - 50 = 2150，赠课 2")
    void quote_packagePlusPromotion() {
        when(coursePackageMapper.selectById(2L)).thenReturn(pkg());
        Promotion p = promotion(1);
        p.setDiscountAmount(new BigDecimal("50.00"));
        when(promotionMapper.selectOne(any())).thenReturn(p);

        PricingQuoteVO q = pricingService.quote(1L, 2L, "PROMO", null, 5L);

        assertThat(q.getPackageDiscount()).isEqualByComparingTo("200.00");
        assertThat(q.getPromotionDiscount()).isEqualByComparingTo("50.00");
        assertThat(q.getPayable()).isEqualByComparingTo("2150.00");
        assertThat(q.getBonusLessons()).isEqualByComparingTo("2");
        assertThat(q.getTotalLessons()).isEqualByComparingTo("26");
    }

    @Test
    @DisplayName("无效/过期优惠券：停用、超过有效期均拒绝")
    void quote_invalidPromotion() {
        Promotion disabled = promotion(1);
        disabled.setDiscountAmount(new BigDecimal("50"));
        disabled.setStatus(0);
        when(promotionMapper.selectOne(any())).thenReturn(disabled);
        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, 5L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("停用");

        Promotion expired = promotion(1);
        expired.setDiscountAmount(new BigDecimal("50"));
        expired.setValidTo(LocalDateTime.now().minusDays(1));
        when(promotionMapper.selectOne(any())).thenReturn(expired);
        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, 5L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("有效期");
    }

    @Test
    @DisplayName("每生限领：已达上限拒绝")
    void quote_perStudentLimit() {
        Promotion p = promotion(1);
        p.setDiscountAmount(new BigDecimal("50"));
        when(promotionMapper.selectOne(any())).thenReturn(p);
        when(promotionRedemptionMapper.countActiveByStudent(1L, 5L)).thenReturn(1L);

        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, 5L))
                .isInstanceOf(BusinessException.class).hasMessageContaining("领取次数");
    }

    @Test
    @DisplayName("配额：total_quota=0 不可用；已领完拒绝")
    void quote_quotaRules() {
        Promotion zero = promotion(1);
        zero.setDiscountAmount(new BigDecimal("50"));
        zero.setTotalQuota(0);
        when(promotionMapper.selectOne(any())).thenReturn(zero);
        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不可用");

        Promotion full = promotion(1);
        full.setDiscountAmount(new BigDecimal("50"));
        full.setTotalQuota(10);
        full.setUsedCount(10);
        when(promotionMapper.selectOne(any())).thenReturn(full);
        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已领完");
    }

    @Test
    @DisplayName("最低消费：未达门槛拒绝")
    void quote_minAmount() {
        Promotion p = promotion(1);
        p.setDiscountAmount(new BigDecimal("50"));
        p.setMinAmount(new BigDecimal("1200"));
        when(promotionMapper.selectOne(any())).thenReturn(p);

        assertThatThrownBy(() -> pricingService.quote(1L, null, "PROMO", 10, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("最低消费");
    }

    @Test
    @DisplayName("非法课时/跨课程套餐：400")
    void quote_invalidInputs() {
        assertThatThrownBy(() -> pricingService.quote(1L, null, null, 0, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("1~200");

        CoursePackage other = pkg();
        other.setCourseId(99L);
        when(coursePackageMapper.selectById(2L)).thenReturn(other);
        assertThatThrownBy(() -> pricingService.quote(1L, 2L, null, null, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("不匹配");
    }
}
