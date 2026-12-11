package com.pzhu.eduadmin.modules.evaluation.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/** 课表分享链接（免登录只读访问）。 */
@Data
@TableName("schedule_share")
public class ScheduleShare {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String token;

    private Long parentUserId;

    private Long studentId;

    private LocalDateTime expireTime;

    /** 1-有效，0-已失效 */
    private Integer status;

    private Integer viewCount;

    private LocalDateTime lastViewTime;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;
}
