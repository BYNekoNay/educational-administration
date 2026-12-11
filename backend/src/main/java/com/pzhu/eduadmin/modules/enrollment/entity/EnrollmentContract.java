package com.pzhu.eduadmin.modules.enrollment.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 报名合同/协议归档。
 * 状态：1-待签署，2-已签署，3-已归档，4-已终止（退费通过自动终止）。
 */
@Data
@TableName("enrollment_contract")
public class EnrollmentContract {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long enrollmentId;

    private Long studentId;

    /** 受保护文件地址（/api/files/{storedName}） */
    private String fileUrl;

    private String fileName;

    /** 1-待签署，2-已签署，3-已归档，4-已终止 */
    private Integer status;

    private String remark;

    private Long uploaderId;

    private LocalDateTime signedTime;

    /** 退费终止时关联的退费单ID */
    private Long refundRecordId;

    /** 合同版本（签署时记录，默认 v1.0） */
    private String contractVersion;

    /** 签署人用户ID */
    private Long signerId;

    /** 签署人姓名 */
    private String signerName;

    /** 签署IP */
    private String signIp;

    /** 签署客户端UA */
    private String signUserAgent;

    /** 签署后自动生成的归档 PDF 地址（/api/files/{storedName}） */
    private String signedPdfUrl;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 关联展示字段（不存库）----
    @TableField(exist = false)
    private String studentName;

    @TableField(exist = false)
    private String courseName;

    @TableField(exist = false)
    private Long courseId;
}
