package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("payment_record")
public class PaymentRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long enrollmentId;

    private Long studentId;

    private Long courseId;

    /** 授予总课时 = 购买课时 + 套餐赠课 + 活动赠课（财务不变量） */
    private BigDecimal lessonCount;

    /** 实付金额（财务不变量） */
    private BigDecimal amount;

    /** 优惠前原价（V23 计价快照） */
    private BigDecimal originalAmount;

    /** 优惠合计：套餐让利 + 优惠券抵扣（V23） */
    private BigDecimal discountAmount;

    /** 赠送课时快照（仅展示/审计，不从 lessonCount 剥离，V23） */
    private BigDecimal bonusLessons;

    /** 购买使用的阶梯课时包ID（V23） */
    private Long packageId;

    /** 使用的优惠券ID（V23） */
    private Long promotionId;

    /** 折后单价快照（V23） */
    private BigDecimal unitPrice;

    /** 客户端幂等键（V23，uk_payment_biz_no） */
    private String bizNo;

    /** 乐观锁版本号（V23，替代秒级 update_time） */
    private Integer version;

    private Integer payType;

    /** 电子收据编号（RCPT-8位流水，V17，唯一） */
    private String receiptNo;

    /** 缴费类别：1-新报，2-续费（V17） */
    private Integer payCategory;

    private LocalDateTime payTime;

    private Long operatorId;

    private String operatorRole;

    private String remark;

    /** 1-正常，2-已作废（V38） */
    private Integer status;

    /** 作废原因（V38） */
    private String voidReason;

    /** 作废时间（V38） */
    private LocalDateTime voidTime;

    /** 作废操作人（V38） */
    private Long voidOperatorId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 关联名称（不存库）----
    @TableField(exist = false)
    private String studentName;

    @TableField(exist = false)
    private String courseName;

    /** 优惠码（入参/展示，不持久化；核销后以 promotion_id 为准） */
    @TableField(exist = false)
    private String promotionCode;
}
