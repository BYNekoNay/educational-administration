package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 优惠券 / 促销活动（V23）。 */
@Data
@TableName("promotion")
public class Promotion {

    @TableId(type = IdType.AUTO)
    private Long id;

    @NotBlank(message = "优惠码不能为空")
    @Size(max = 32, message = "优惠码不能超过32字符")
    private String code;

    @NotBlank(message = "优惠券名称不能为空")
    @Size(max = 50, message = "优惠券名称不能超过50字")
    private String name;

    /** 1-满减，2-折扣，3-活动赠课 */
    @NotNull(message = "优惠类型不能为空")
    private Integer type;

    /** 满减金额（type=1） */
    private BigDecimal discountAmount;

    /** 折扣系数（type=2，如 0.85） */
    private BigDecimal discountRate;

    /** 赠送课时（type=3） */
    private BigDecimal bonusLessons;

    private BigDecimal minAmount;

    @NotNull(message = "生效时间不能为空")
    private LocalDateTime validFrom;

    @NotNull(message = "失效时间不能为空")
    private LocalDateTime validTo;

    /** 总配额；NULL=不限量，0=不可用。编辑回“不限量”时需把 null 显式写库 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer totalQuota;

    private Integer perStudentLimit;

    private Integer usedCount;

    /** 退费是否回退配额：1-回退（仅课时未消耗），0-不回退 */
    private Integer quotaReturnOnRefund;

    /** 1-启用，0-停用 */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
