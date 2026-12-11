package com.pzhu.eduadmin.modules.exam.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("exam_signup")
public class ExamSignup {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long examId;

    private Long studentId;

    private BigDecimal score;

    private String certificateNo;

    /** 1=已报名, 2=已考试, 3=已发证（与 sql/schema.sql 及前端文案一致） */
    private Integer status;

    /** 证书状态：1-有效，2-已撤销；NULL 视为历史有效（V38） */
    private Integer certificateStatus;

    /** 考级项目名称（不持久化） */
    @TableField(exist = false)
    private String examName;

    /** 学员姓名（不持久化） */
    @TableField(exist = false)
    private String studentName;

    /** 证书文件链接 */
    private String certificateFileUrl;

    /** 发证时间（V16） */
    private LocalDateTime certificateIssuedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
