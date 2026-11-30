package com.pzhu.eduadmin.modules.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 阶段成长报告（V21）。
 * <p>唯一键 uk_student_period(student_id, period_type, period_start) 不含 is_deleted，
 * 删除后重建必须先恢复历史行（仓库通用约定）。version 为统计快照版本，重算 +1 并做 CAS。</p>
 */
@Data
@TableName("student_growth_report")
public class StudentGrowthReport {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    /** 1-月度，2-学期 */
    private Integer periodType;

    private LocalDate periodStart;

    private LocalDate periodEnd;

    /** 统计快照 JSON（出勤/实消课时/证书/学情标签/作业三分类） */
    private String statsJson;

    private String teacherComment;

    private Long teacherId;

    /** 1-草稿，2-已发布 */
    private Integer status;

    private Integer version;

    private LocalDateTime publishedAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    /** 学员姓名（不持久化） */
    @TableField(exist = false)
    private String studentName;

    /** 班级名称（不持久化） */
    @TableField(exist = false)
    private String className;
}
