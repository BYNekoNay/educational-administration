package com.pzhu.eduadmin.modules.schedule.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 排课模板（班级 + 每周固定节次）。 */
@Data
@TableName("schedule_template")
public class ScheduleTemplate {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String templateName;

    private Long classId;

    /** 1-启用，0-停用 */
    private Integer status;

    private String remark;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    @TableField(exist = false)
    private String className;

    @TableField(exist = false)
    private String courseName;

    @TableField(exist = false)
    private Integer itemCount;

    @TableField(exist = false)
    private List<ScheduleTemplateItem> items;
}
