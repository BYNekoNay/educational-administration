package com.pzhu.eduadmin.modules.finance.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 家长一键续费请求体（POST /api/finance/parent/renewals）。
 * <p>安全约束：后端严禁信任任何前端传入的单价/金额——金额一律由服务端
 * 经统一计价引擎（PricingService）推导计算。</p>
 */
@Data
public class ParentRenewalRequest {

    /** 为哪个学员续费（家长可绑定多名学员） */
    @NotNull(message = "学员ID不能为空")
    private Long studentId;

    /** 续费的课程（对应课时账户） */
    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    /**
     * 续费课时数（未选课时包时必填，1~200）。
     * 选课时包时以套餐购买课时为准，本字段可空。
     */
    private Integer lessons;

    /** 模拟支付方式（WECHAT/ALIPAY，仅入备注展示，支付类型统一落模拟支付） */
    private String payMethod;

    /** 阶梯课时包ID（V23，可选） */
    private Long packageId;

    /** 优惠码（V23，可选） */
    private String promotionCode;

    /** 客户端幂等键（V52 起必填；同一笔续费双击/重试必须复用，重复提交返回原缴费记录） */
    @NotBlank(message = "续费请求流水号不能为空")
    @Size(max = 64, message = "续费请求流水号长度不能超过64")
    private String bizNo;
}
