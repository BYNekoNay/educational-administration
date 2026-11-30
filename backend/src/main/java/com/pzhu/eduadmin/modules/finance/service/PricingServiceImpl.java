package com.pzhu.eduadmin.modules.finance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.modules.course.entity.Course;
import com.pzhu.eduadmin.modules.course.mapper.CourseMapper;
import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;
import com.pzhu.eduadmin.modules.finance.mapper.CoursePackageMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionMapper;
import com.pzhu.eduadmin.modules.finance.mapper.PromotionRedemptionMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 统一计价引擎与套餐/优惠券管理实现（V23）。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PricingServiceImpl implements PricingService {

    private static final int MAX_LESSONS = 200;

    private final CourseMapper courseMapper;
    private final CoursePackageMapper coursePackageMapper;
    private final PromotionMapper promotionMapper;
    private final PromotionRedemptionMapper promotionRedemptionMapper;
    private final OperationLogService operationLogService;

    // ==================== 计价 ====================

    @Override
    public PricingQuoteVO quote(Long courseId, Long packageId, String promotionCode,
                                Integer lessons, Long studentId) {
        if (courseId == null) {
            throw new BusinessException(400, "课程ID不能为空");
        }
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        if (course.getPrice() == null || course.getPrice().signum() <= 0
                || course.getTotalLessons() == null || course.getTotalLessons() <= 0) {
            throw new BusinessException(409, "课程价格配置异常，无法计价");
        }
        // 4 位 HALF_UP 单价中间值，2 位收尾
        BigDecimal unitPrice = course.getPrice()
                .divide(BigDecimal.valueOf(course.getTotalLessons()), 4, RoundingMode.HALF_UP);

        BigDecimal purchased;
        BigDecimal originalAmount;
        BigDecimal amountAfterPackage;
        BigDecimal packageDiscount = BigDecimal.ZERO;
        BigDecimal bonusLessons = BigDecimal.ZERO;
        String packageName = null;
        Long resolvedPackageId = null;

        if (packageId != null) {
            CoursePackage pkg = coursePackageMapper.selectById(packageId);
            if (pkg == null || !Integer.valueOf(1).equals(pkg.getStatus())) {
                throw new BusinessException(404, "课时包不存在或已下架");
            }
            if (!Objects.equals(pkg.getCourseId(), courseId)) {
                throw new BusinessException(400, "课时包与课程不匹配");
            }
            purchased = pkg.getLessonCount();
            if (purchased == null || purchased.signum() <= 0) {
                throw new BusinessException(409, "课时包配置异常，无法计价");
            }
            originalAmount = unitPrice.multiply(purchased).setScale(2, RoundingMode.HALF_UP);
            BigDecimal packagePrice = pkg.getPrice() != null
                    ? pkg.getPrice().setScale(2, RoundingMode.HALF_UP) : originalAmount;
            // 套餐让利仅用于展示；实收以套餐价为准（套餐价高于原价时如实收取）
            packageDiscount = originalAmount.subtract(packagePrice).max(BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
            amountAfterPackage = packagePrice;
            bonusLessons = pkg.getGiftLessons() != null ? pkg.getGiftLessons() : BigDecimal.ZERO;
            packageName = pkg.getName() != null && !pkg.getName().isBlank()
                    ? pkg.getName() : purchased.stripTrailingZeros().toPlainString() + " 课时包";
            resolvedPackageId = pkg.getId();
        } else {
            if (lessons == null || lessons < 1 || lessons > MAX_LESSONS) {
                throw new BusinessException(400, "购买课时须为 1~200 的整数（或选择课时包）");
            }
            purchased = BigDecimal.valueOf(lessons);
            originalAmount = unitPrice.multiply(purchased).setScale(2, RoundingMode.HALF_UP);
            amountAfterPackage = originalAmount;
        }

        BigDecimal promotionDiscount = BigDecimal.ZERO;
        Long promotionId = null;
        String promotionName = null;
        String resolvedPromotionCode = null;

        if (promotionCode != null && !promotionCode.isBlank()) {
            Promotion promotion = promotionMapper.selectOne(new LambdaQueryWrapper<Promotion>()
                    .eq(Promotion::getCode, promotionCode.trim()));
            if (promotion == null) {
                throw new BusinessException(404, "优惠码不存在");
            }
            validatePromotion(promotion, amountAfterPackage, studentId);
            promotionId = promotion.getId();
            promotionName = promotion.getName();
            resolvedPromotionCode = promotion.getCode();
            switch (promotion.getType() == null ? 0 : promotion.getType()) {
                case 1 -> {
                    BigDecimal discount = promotion.getDiscountAmount() != null
                            ? promotion.getDiscountAmount() : BigDecimal.ZERO;
                    promotionDiscount = discount.min(amountAfterPackage).max(BigDecimal.ZERO)
                            .setScale(2, RoundingMode.HALF_UP);
                }
                case 2 -> {
                    BigDecimal rate = promotion.getDiscountRate();
                    if (rate == null || rate.signum() <= 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
                        throw new BusinessException(409, "优惠券折扣配置异常");
                    }
                    BigDecimal payable = amountAfterPackage.multiply(rate)
                            .setScale(2, RoundingMode.HALF_UP);
                    promotionDiscount = amountAfterPackage.subtract(payable)
                            .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
                }
                case 3 -> {
                    BigDecimal bonus = promotion.getBonusLessons() != null
                            ? promotion.getBonusLessons() : BigDecimal.ZERO;
                    bonusLessons = bonusLessons.add(bonus);
                }
                default -> throw new BusinessException(409, "优惠券类型不支持");
            }
        }

        BigDecimal payable = amountAfterPackage.subtract(promotionDiscount)
                .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalLessons = purchased.add(bonusLessons);
        BigDecimal finalUnitPrice = totalLessons.signum() > 0
                ? payable.divide(totalLessons, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        return PricingQuoteVO.builder()
                .courseId(courseId)
                .purchasedLessons(purchased)
                .originalAmount(originalAmount)
                .packageDiscount(packageDiscount)
                .promotionDiscount(promotionDiscount)
                .bonusLessons(bonusLessons)
                .totalLessons(totalLessons)
                .payable(payable)
                .unitPrice(finalUnitPrice)
                .packageId(resolvedPackageId)
                .packageName(packageName)
                .promotionId(promotionId)
                .promotionCode(resolvedPromotionCode)
                .promotionName(promotionName)
                .build();
    }

    private void validatePromotion(Promotion promotion, BigDecimal amount, Long studentId) {
        if (!Integer.valueOf(1).equals(promotion.getStatus())) {
            throw new BusinessException(409, "优惠券已停用");
        }
        LocalDateTime now = LocalDateTime.now();
        if (promotion.getValidFrom() == null || promotion.getValidTo() == null
                || now.isBefore(promotion.getValidFrom()) || now.isAfter(promotion.getValidTo())) {
            throw new BusinessException(409, "优惠券不在有效期");
        }
        BigDecimal minAmount = promotion.getMinAmount() != null
                ? promotion.getMinAmount() : BigDecimal.ZERO;
        if (amount.compareTo(minAmount) < 0) {
            throw new BusinessException(409, "未达到优惠券最低消费金额 " + minAmount.stripTrailingZeros().toPlainString() + " 元");
        }
        if (promotion.getTotalQuota() != null && promotion.getTotalQuota() <= 0) {
            throw new BusinessException(409, "优惠券不可用");
        }
        int used = promotion.getUsedCount() != null ? promotion.getUsedCount() : 0;
        if (promotion.getTotalQuota() != null && used >= promotion.getTotalQuota()) {
            throw new BusinessException(409, "优惠券已领完");
        }
        if (studentId != null) {
            long active = promotionRedemptionMapper.countActiveByStudent(promotion.getId(), studentId);
            int limit = promotion.getPerStudentLimit() != null ? promotion.getPerStudentLimit() : 1;
            if (active >= limit) {
                throw new BusinessException(409, "该学员已用完此优惠券的领取次数");
            }
        }
    }

    // ==================== 课时包 ====================

    @Override
    public List<CoursePackage> listPackages(Long courseId, boolean activeOnly) {
        List<CoursePackage> list = coursePackageMapper.selectList(
                new LambdaQueryWrapper<CoursePackage>()
                        .eq(courseId != null, CoursePackage::getCourseId, courseId)
                        .eq(activeOnly, CoursePackage::getStatus, 1)
                        .orderByAsc(CoursePackage::getCourseId)
                        .orderByAsc(CoursePackage::getLessonCount));
        if (list.isEmpty()) {
            return list;
        }
        Set<Long> courseIds = list.stream().map(CoursePackage::getCourseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!courseIds.isEmpty()) {
            Map<Long, String> names = courseMapper.selectBatchIds(courseIds).stream()
                    .collect(Collectors.toMap(Course::getId, Course::getName, (a, b) -> a));
            list.forEach(p -> p.setCourseName(names.getOrDefault(p.getCourseId(), "")));
        }
        return list;
    }

    @Override
    public CoursePackage createPackage(CoursePackage pkg) {
        validatePackage(pkg);
        if (pkg.getStatus() == null) pkg.setStatus(1);
        try {
            coursePackageMapper.insert(pkg);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该课程已存在相同购买课时的套餐");
        }
        logSafe("阶梯课时包", "新建套餐（课程ID=" + pkg.getCourseId()
                + "，课时=" + pkg.getLessonCount() + "，价格=" + pkg.getPrice() + "，id=" + pkg.getId() + "）");
        return pkg;
    }

    @Override
    public CoursePackage updatePackage(CoursePackage pkg) {
        if (pkg.getId() == null) {
            throw new BusinessException(400, "套餐ID不能为空");
        }
        CoursePackage existing = coursePackageMapper.selectById(pkg.getId());
        if (existing == null) {
            throw new BusinessException(404, "套餐不存在");
        }
        // 禁止修改所属课程，避免历史缴费引用错课程
        pkg.setCourseId(existing.getCourseId());
        validatePackage(pkg);
        if (pkg.getStatus() == null) pkg.setStatus(existing.getStatus());
        try {
            coursePackageMapper.updateById(pkg);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "该课程已存在相同购买课时的套餐");
        }
        logSafe("阶梯课时包", "修改套餐（id=" + pkg.getId() + "）");
        return coursePackageMapper.selectById(pkg.getId());
    }

    @Override
    public void deletePackage(Long id) {
        CoursePackage existing = coursePackageMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "套餐不存在");
        }
        coursePackageMapper.deleteById(id);
        logSafe("阶梯课时包", "删除套餐（id=" + id + "）");
    }

    private void validatePackage(CoursePackage pkg) {
        if (pkg.getCourseId() == null) {
            throw new BusinessException(400, "课程ID不能为空");
        }
        Course course = courseMapper.selectById(pkg.getCourseId());
        if (course == null) {
            throw new BusinessException(404, "课程不存在");
        }
        if (pkg.getLessonCount() == null || pkg.getLessonCount().signum() <= 0) {
            throw new BusinessException(400, "购买课时必须大于0");
        }
        if (pkg.getPrice() == null || pkg.getPrice().signum() <= 0) {
            throw new BusinessException(400, "套餐价格必须大于0");
        }
        if (pkg.getGiftLessons() != null && pkg.getGiftLessons().signum() < 0) {
            throw new BusinessException(400, "赠送课时不能为负数");
        }
        if (pkg.getGiftLessons() == null) {
            pkg.setGiftLessons(BigDecimal.ZERO);
        }
        if (pkg.getName() == null) {
            pkg.setName("");
        }
    }

    // ==================== 优惠券 ====================

    @Override
    public List<Promotion> listPromotions() {
        return promotionMapper.selectList(new LambdaQueryWrapper<Promotion>()
                .orderByDesc(Promotion::getId));
    }

    @Override
    public Promotion createPromotion(Promotion promotion) {
        normalizeAndValidatePromotion(promotion);
        promotion.setUsedCount(0);
        if (promotion.getStatus() == null) promotion.setStatus(1);
        try {
            promotionMapper.insert(promotion);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "优惠码已存在，请更换");
        }
        logSafe("优惠券管理", "新建优惠券（code=" + promotion.getCode() + "，id=" + promotion.getId() + "）");
        return promotion;
    }

    @Override
    public Promotion updatePromotion(Promotion promotion) {
        if (promotion.getId() == null) {
            throw new BusinessException(400, "优惠券ID不能为空");
        }
        Promotion existing = promotionMapper.selectById(promotion.getId());
        if (existing == null) {
            throw new BusinessException(404, "优惠券不存在");
        }
        // 优惠码不可变更：历史核销记录保存的是核销时快照
        promotion.setCode(existing.getCode());
        promotion.setUsedCount(null);
        normalizeAndValidatePromotion(promotion);
        if (promotion.getStatus() == null) promotion.setStatus(existing.getStatus());
        promotionMapper.updateById(promotion);
        logSafe("优惠券管理", "修改优惠券（id=" + promotion.getId() + "）");
        return promotionMapper.selectById(promotion.getId());
    }

    @Override
    public Promotion togglePromotion(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new BusinessException(400, "状态只能为 0（停用）或 1（启用）");
        }
        Promotion existing = promotionMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "优惠券不存在");
        }
        Promotion update = new Promotion();
        update.setId(id);
        update.setStatus(status);
        promotionMapper.updateById(update);
        logSafe("优惠券管理", (status == 1 ? "启用" : "停用") + "优惠券（id=" + id + "）");
        return promotionMapper.selectById(id);
    }

    private void normalizeAndValidatePromotion(Promotion promotion) {
        if (promotion.getCode() == null || promotion.getCode().isBlank()) {
            throw new BusinessException(400, "优惠码不能为空");
        }
        promotion.setCode(promotion.getCode().trim());
        if (promotion.getName() == null || promotion.getName().isBlank()) {
            throw new BusinessException(400, "优惠券名称不能为空");
        }
        if (promotion.getType() == null || promotion.getType() < 1 || promotion.getType() > 3) {
            throw new BusinessException(400, "优惠类型只能为 1（满减）/2（折扣）/3（赠课）");
        }
        if (promotion.getValidFrom() == null || promotion.getValidTo() == null) {
            throw new BusinessException(400, "有效期不能为空");
        }
        if (!promotion.getValidTo().isAfter(promotion.getValidFrom())) {
            throw new BusinessException(400, "失效时间必须晚于生效时间");
        }
        if (promotion.getMinAmount() == null) {
            promotion.setMinAmount(BigDecimal.ZERO);
        } else if (promotion.getMinAmount().signum() < 0) {
            throw new BusinessException(400, "最低消费金额不能为负数");
        }
        if (promotion.getPerStudentLimit() == null) {
            promotion.setPerStudentLimit(1);
        } else if (promotion.getPerStudentLimit() < 1) {
            throw new BusinessException(400, "每生限领次数至少为1");
        }
        if (promotion.getTotalQuota() != null && promotion.getTotalQuota() <= 0) {
            throw new BusinessException(400, "总配额必须大于0；不限量请留空");
        }
        if (promotion.getQuotaReturnOnRefund() == null) {
            promotion.setQuotaReturnOnRefund(0);
        }
        switch (promotion.getType()) {
            case 1 -> {
                if (promotion.getDiscountAmount() == null || promotion.getDiscountAmount().signum() <= 0) {
                    throw new BusinessException(400, "满减金额必须大于0");
                }
                promotion.setDiscountRate(null);
                promotion.setBonusLessons(null);
            }
            case 2 -> {
                if (promotion.getDiscountRate() == null
                        || promotion.getDiscountRate().signum() <= 0
                        || promotion.getDiscountRate().compareTo(BigDecimal.ONE) >= 0) {
                    throw new BusinessException(400, "折扣系数须在 (0,1) 之间，如 0.85");
                }
                promotion.setDiscountAmount(null);
                promotion.setBonusLessons(null);
            }
            default -> {
                if (promotion.getBonusLessons() == null || promotion.getBonusLessons().signum() <= 0) {
                    throw new BusinessException(400, "赠送课时必须大于0");
                }
                promotion.setDiscountAmount(null);
                promotion.setDiscountRate(null);
            }
        }
    }

    private void logSafe(String module, String content) {
        try {
            operationLogService.log(module, content);
        } catch (Exception e) {
            log.warn("操作日志写入失败: {}", e.getMessage());
        }
    }
}
