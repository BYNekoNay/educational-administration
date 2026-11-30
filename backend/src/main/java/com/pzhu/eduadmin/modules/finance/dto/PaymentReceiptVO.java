package com.pzhu.eduadmin.modules.finance.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 电子缴费收据（家长端与管理后台共用）。
 * <p>单价 = 实付金额 / 购买课时（本笔实收口径）；status=INVALID 表示该笔缴费
 * 关联的退费已审核通过（课时已扣回），收据作废。</p>
 */
@Data
@Builder
public class PaymentReceiptVO {

    /** 电子收据编号（RCPT-XXXXXXXX） */
    private String receiptNo;

    /** 缴费记录 ID */
    private Long paymentNo;

    // ---- 机构抬头（系统机构配置）----
    private String orgName;
    private String campus;
    private String contactPhone;
    private String address;

    // ---- 明细 ----
    private String studentName;
    private String courseName;
    /** 缴费类型：新报 / 续费 */
    private String payCategoryText;
    /** 购买课时 */
    private BigDecimal lessonCount;
    /** 本笔单价（实付金额 ÷ 授予总课时） */
    private BigDecimal unitPrice;
    /** 实付金额 */
    private BigDecimal amount;

    // ---- 优惠明细（V23；旧缴费记录为空）----
    /** 优惠前原价 */
    private BigDecimal originalAmount;
    /** 优惠合计（套餐 + 优惠券） */
    private BigDecimal discountAmount;
    /** 赠送课时 */
    private BigDecimal bonusLessons;
    /** 套餐名称 */
    private String packageName;
    /** 优惠券名称 */
    private String promotionName;
    /** 支付方式文本（现金 / 模拟支付 / 其他） */
    private String payTypeText;
    /** 缴费时间 */
    private LocalDateTime payTime;

    /** 收据状态：VALID-有效 / INVALID-已全额退费作废 */
    private String status;
}
