package com.pzhu.eduadmin.modules.finance.dto;

import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;

/** 家长一键续费返回体：便于 H5 直接跳转电子收据页 */
@Data
@Builder
public class ParentRenewalResult {

    /** 新建的缴费记录 ID */
    private Long paymentId;

    /** 电子收据编号（RCPT-XXXXXXXX） */
    private String receiptNo;

    /** 实付金额（后端按课程单价精确计算） */
    private BigDecimal amount;

    /** 续费后的课时账户剩余课时 */
    private BigDecimal remainingLessons;

    /** 课程名称 */
    private String courseName;
}
