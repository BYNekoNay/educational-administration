package com.pzhu.eduadmin.modules.evaluation.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 家长评价：已结课课次评价或课程/教师评价。 */
@Data
@TableName("lesson_evaluation")
public class LessonEvaluation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 1-课次评价，2-课程/教师评价 */
    private Integer evaluationType;

    private Long parentUserId;

    private Long studentId;

    private Long lessonId;

    private Long courseId;

    private Long teacherId;

    /** 1-5 星 */
    private Integer rating;

    private String content;

    private String reply;

    private Long replyBy;

    private LocalDateTime replyTime;

    /** 1-显示，0-隐藏 */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 关联展示字段 ----
    @TableField(exist = false)
    private String studentName;

    @TableField(exist = false)
    private String courseName;

    @TableField(exist = false)
    private String teacherName;

    @TableField(exist = false)
    private LocalDate lessonDate;

    @TableField(exist = false)
    private String className;
}
