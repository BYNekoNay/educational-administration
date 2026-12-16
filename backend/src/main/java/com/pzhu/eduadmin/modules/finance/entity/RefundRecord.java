package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("refund_record")
public class RefundRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long paymentRecordId;

    private Long enrollmentId;

    private Long applicantId;

    private String applicantRole;

    private Long auditorId;

    private BigDecimal amount;

    private BigDecimal lessonCount;

    private Integer status;

    /** 审核备注（驳回原因 / 通过附言），V14 新增 */
    private String auditRemark;

    /** 退费审核时间（收付实现制对账基准，V24） */
    private LocalDateTime auditTime;

    /**
     * INC-72：退班联动生成的退费单保存「退班前状态快照」（JSON）。
     * 退班是直接生效的，退费单一旦被驳回，学员已退班而课时余额留在账户，
     * 系统又没有「撤销退班」入口，余额会永久冻结。审核驳回时据本快照把学员恢复到退班前状态。
     * 非退班联动的普通退费单为 null。
     */
    private String withdrawSnapshot;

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
    private String applicantName;
}
