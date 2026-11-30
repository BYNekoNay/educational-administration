package com.pzhu.eduadmin.modules.finance.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 统一计价预览请求（POST /api/finance/pricing/preview）。 */
@Data
public class PricingQuoteRequest {

    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    /** 阶梯课时包ID（可选）；选择后忽略 lessons，按套餐购买课时计价 */
    private Long packageId;

    /** 优惠码（可选） */
    private String promotionCode;

    /** 自定义购买课时（未选套餐时必填，1~200） */
    private Integer lessons;

    /** 学员ID：家长预览必填（用于每生限领校验），管理端可由报名记录带出 */
    private Long studentId;
}
