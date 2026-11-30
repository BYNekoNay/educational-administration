package com.pzhu.eduadmin.modules.finance.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("lesson_account")
public class LessonAccount {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    private Long courseId;

    private BigDecimal totalLessons;

    private BigDecimal remainingLessons;

    private LocalDate expireDate;

    @JsonIgnore
    @Version
    private Integer version;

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

    // ---- 续费定价参考（不存库，软删/下架课程为 null）----
    /** 课程整包价格 */
    @TableField(exist = false)
    private BigDecimal coursePrice;

    /** 课程总课时（单价 = coursePrice / courseTotalLessons） */
    @TableField(exist = false)
    private Integer courseTotalLessons;
}
