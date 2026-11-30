package com.pzhu.eduadmin.modules.student.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 学员异动日志（V18）：停课/复课/转班的审计留痕，管理端与家长端均可查询。
 */
@Data
@TableName("student_status_log")
public class StudentStatusLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    /** 1-停课，2-复课，3-转班 */
    private Integer changeType;

    /** 变更前学员状态 */
    private Integer fromStatus;

    /** 变更后学员状态 */
    private Integer toStatus;

    /** 转班：原班级 */
    private Long fromClassId;

    /** 转班：目标班级 */
    private Long toClassId;

    /** 停课开始日期 */
    private LocalDate suspendStartDate;

    /** 停课结束日期（复课日） */
    private LocalDate suspendEndDate;

    /** 复课课时有效期顺延天数 */
    private Integer extendedDays;

    /** 异动原因 */
    private String reason;

    /** 操作人 */
    private Long operatorId;

    private LocalDateTime createdAt;

    // ---- 展示名称（不持久化）----
    @TableField(exist = false)
    private String studentName;

    @TableField(exist = false)
    private String fromClassName;

    @TableField(exist = false)
    private String toClassName;

    @TableField(exist = false)
    private String operatorName;
}
