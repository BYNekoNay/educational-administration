package com.pzhu.eduadmin.modules.enrollment.dto;

import jakarta.validation.constraints.DecimalMin;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 「通过并收款」请求体。
 *
 * <p>金额与课时数可省略：省略时由服务端按课程整包价 / 总课时推导，
 * 绝不信任前端默认值。显式传入时仅用于现场议价场景（仍需 &gt; 0）。</p>
 */
@Data
public class ApproveAndPayRequest {

    /** 缴费金额（可选，缺省取课程 price） */
    @DecimalMin(value = "0.01", message = "缴费金额必须大于 0")
    private BigDecimal amount;

    /** 购买课时数（可选，缺省取课程 totalLessons） */
    @DecimalMin(value = "0.01", message = "课时数必须大于 0")
    private BigDecimal lessonCount;

    /** 支付方式：1-现金，2-模拟支付（默认），3-其他 */
    private Integer payType;

    /** 备注（选填） */
    private String remark;
}
