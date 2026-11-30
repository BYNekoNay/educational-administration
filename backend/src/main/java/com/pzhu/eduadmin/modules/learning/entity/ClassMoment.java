package com.pzhu.eduadmin.modules.learning.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/** 课堂瞬间（V21）：教师按班级/课次发布的图文动态。 */
@Data
@TableName("class_moment")
public class ClassMoment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long classId;

    /** 关联课次（可空） */
    private Long lessonId;

    private Long teacherId;

    private String content;

    /** 图片路径 JSON 数组（最多 9 张，复用 /api/files/upload） */
    private String imageUrls;

    /** 客户端幂等键（防连点重复发布） */
    private String clientToken;

    /** 1-正常，2-隐藏 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    /** 班级名称（不持久化，列表展示用） */
    @TableField(exist = false)
    private String className;

    /** 教师姓名（不持久化，管理端/家长端展示用） */
    @TableField(exist = false)
    private String teacherName;
}
