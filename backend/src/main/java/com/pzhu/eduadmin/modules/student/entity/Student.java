package com.pzhu.eduadmin.modules.student.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("student")
public class Student {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private Integer gender;

    private LocalDate birthday;

    private String school;

    private String contactPhone;

    /** 1=在读, 2=停课, 4=已退班 */
    private Integer status;

    /** 停课时间（status=2 时有值，V18） */
    private java.time.LocalDateTime suspendedAt;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    /** 绑定的家长姓名（不持久化，回填用，多个家长用顿号分隔） */
    @TableField(exist = false)
    private String parentName;

    /** 剩余课时合计（lesson_account.remaining_lessons 汇总，不持久化） */
    @TableField(exist = false)
    private java.math.BigDecimal remainingLessons;

    /** 欠费课时合计（attendance.arrear_lessons>0 汇总，不持久化） */
    @TableField(exist = false)
    private java.math.BigDecimal arrears;

    /** 最近一次考勤/课次日期 yyyy-MM-dd（不持久化） */
    @TableField(exist = false)
    private String lastLessonDate;

    /** 最新报名合同状态：SIGNED/PENDING/TERMINATED/NONE（不持久化） */
    @TableField(exist = false)
    private String contractStatus;

    /**
     * 剩余课时按课程拆分（INC-52）：[{courseId, courseName, amount}]，不持久化。
     * 列表"剩余课时"列展示合计，hover 展开为分课程明细，方便区分不同单价的课程。
     */
    @TableField(exist = false)
    private java.util.List<java.util.Map<String, Object>> remainingByCourse;
}
