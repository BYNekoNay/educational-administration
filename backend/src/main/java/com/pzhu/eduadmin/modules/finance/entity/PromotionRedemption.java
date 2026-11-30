package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 优惠核销记录（V23）：一笔缴费最多一条有效核销。 */
@Data
@TableName("promotion_redemption")
public class PromotionRedemption {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long promotionId;

    private Long paymentRecordId;

    private Long studentId;

    private String promotionCode;

    private BigDecimal discountAmount;

    private BigDecimal bonusLessons;

    /** 1-有效，2-已撤销 */
    private Integer status;

    private LocalDateTime revokedAt;

    private String revokeReason;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
