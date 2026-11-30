package com.pzhu.eduadmin.modules.finance.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 家长一键续费请求体（POST /api/parent/renewals）。
 * <p>安全约束：后端严禁信任任何前端传入的单价/金额——金额一律由服务端
 * 从课程表单价推导计算。</p>
 */
@Data
public class ParentRenewalRequest {

    /** 为哪个学员续费（家长可绑定多名学员） */
    @NotNull(message = "学员ID不能为空")
    private Long studentId;

    /** 续费的课程（对应课时账户） */
    @NotNull(message = "课程ID不能为空")
    private Long courseId;

    /** 续费课时数（正整数，1~200） */
    @NotNull(message = "续费课时数不能为空")
    @Min(value = 1, message = "续费课时数至少为1")
    @Max(value = 200, message = "单次续费课时数不能超过200")
    private Integer lessons;

    /** 模拟支付方式（WECHAT/ALIPAY，仅入备注展示，支付类型统一落模拟支付） */
    private String payMethod;
}
