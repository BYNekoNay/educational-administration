package com.pzhu.eduadmin.modules.schedule.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** 排课模板固定节次：每周几、时段、教师、教室。 */
@Data
@TableName("schedule_template_item")
public class ScheduleTemplateItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long templateId;

    /** 星期：1-周一...7-周日 */
    private Integer weekday;

    private Long periodId;

    private Integer periodCount;

    private LocalTime startTime;

    private LocalTime endTime;

    private Long teacherId;

    private Long classroomId;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    @TableField(exist = false)
    private String teacherName;

    @TableField(exist = false)
    private String classroomName;

    @TableField(exist = false)
    private String periodName;
}
