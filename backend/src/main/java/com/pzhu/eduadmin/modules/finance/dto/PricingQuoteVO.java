package com.pzhu.eduadmin.modules.finance.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 统一计价结果（预览与下单共用）。
 *
 * <p>口径：</p>
 * <ul>
 *   <li>{@code originalAmount}：按课程单价 × 购买课时得到的原价；</li>
 *   <li>{@code packageDiscount}：套餐价相对原价的让利；</li>
 *   <li>{@code promotionDiscount}：优惠券抵扣；</li>
 *   <li>{@code payable}：实付（originalAmount - packageDiscount - promotionDiscount）；</li>
 *   <li>{@code totalLessons}：授予总课时 = 购买课时 + 套餐赠课 + 活动赠课；</li>
 *   <li>{@code unitPrice}：折后单价（payable / totalLessons，4 位 HALF_UP）。</li>
 * </ul>
 */
@Data
@Builder
public class PricingQuoteVO {

    private Long courseId;

    /** 购买课时（不含赠课） */
    private BigDecimal purchasedLessons;

    /** 优惠前原价 */
    private BigDecimal originalAmount;

    /** 套餐让利 */
    private BigDecimal packageDiscount;

    /** 优惠券抵扣 */
    private BigDecimal promotionDiscount;

    /** 赠送总课时（套餐赠课 + 活动赠课） */
    private BigDecimal bonusLessons;

    /** 授予总课时（购买 + 赠送） */
    private BigDecimal totalLessons;

    /** 实付金额 */
    private BigDecimal payable;

    /** 折后单价（4 位） */
    private BigDecimal unitPrice;

    private Long packageId;

    private String packageName;

    private Long promotionId;

    private String promotionCode;

    private String promotionName;
}
