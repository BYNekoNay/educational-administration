package com.pzhu.eduadmin.modules.course.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("class_student")
public class ClassStudent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    private Long studentId;

    private LocalDateTime joinTime;

    private Integer status;

    /** 转出/退出时间：还原"某课次当时是否在班" */
    private LocalDateTime leaveTime;

    /** 学员姓名（不持久化） */
    @TableField(exist = false)
    private String studentName;

    /** 教师考勤名单：该课次对应课程的剩余课时（不持久化） */
    @TableField(exist = false)
    private java.math.BigDecimal remainingLessons;

    /** 教师考勤名单：课时账户到期日（不持久化） */
    @TableField(exist = false)
    private java.time.LocalDate expireDate;

    /** 教师考勤名单：历史欠费课时合计（不持久化） */
    @TableField(exist = false)
    private java.math.BigDecimal arrears;

    /** 点名名单来源标注（不持久化）：null=本班在读，"makeup"=补课插班，"left"=课次当日在班但现已离班 */
    @TableField(exist = false)
    private String rosterTag;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
