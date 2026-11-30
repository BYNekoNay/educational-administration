package com.pzhu.eduadmin.modules.finance.service;

import com.pzhu.eduadmin.modules.finance.dto.PricingQuoteVO;
import com.pzhu.eduadmin.modules.finance.entity.CoursePackage;
import com.pzhu.eduadmin.modules.finance.entity.Promotion;

import java.util.List;

/**
 * 统一计价引擎（V23）：线性课时、阶梯课时包、优惠券（满减/折扣/赠课）唯一算价入口。
 *
 * <p>财务不变量：{@code payment_record.amount} 为实付金额；
 * {@code lesson_count} 为授予总课时（购买 + 套餐赠课 + 活动赠课）；
 * {@code bonus_lessons} 仅作审计快照。</p>
 */
public interface PricingService {

    /**
     * 计算价格（纯读，不落库）。
     *
     * @param courseId      课程ID
     * @param packageId     课时包ID（可空）
     * @param promotionCode 优惠码（可空）
     * @param lessons       自定义购买课时（未选套餐时必填）
     * @param studentId     学员ID（用于每生限领校验，可空）
     */
    PricingQuoteVO quote(Long courseId, Long packageId, String promotionCode,
                         Integer lessons, Long studentId);

    // ---- 课时包 ----
    List<CoursePackage> listPackages(Long courseId, boolean activeOnly);

    CoursePackage createPackage(CoursePackage pkg);

    CoursePackage updatePackage(CoursePackage pkg);

    void deletePackage(Long id);

    // ---- 优惠券 ----
    List<Promotion> listPromotions();

    Promotion createPromotion(Promotion promotion);

    Promotion updatePromotion(Promotion promotion);

    Promotion togglePromotion(Long id, Integer status);
}
