package com.pzhu.eduadmin.modules.learning.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("homework")
public class Homework {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long lessonId;

    private Long teacherId;

    @Size(max = 1000, message = "作业内容长度不能超过1000")
    private String content;

    private String attachmentUrl;

    /** 作业截止时间（V37，可为空；创建/更新时不得早于当前时间） */
    private LocalDateTime deadline;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @JsonIgnore
    @TableLogic
    private Integer isDeleted;

    // ---- 提交批改信息（不存库，家长端作业列表/教师端名册填充）----

    /** 提交记录ID（未提交为 null） */
    @TableField(exist = false)
    private Long submissionId;

    /** 0-未提交（无记录推导），1-已提交待批改，2-已批改 */
    @TableField(exist = false)
    private Integer submissionStatus;

    @TableField(exist = false)
    private String submissionContent;

    @TableField(exist = false)
    private String submissionAttachmentUrls;

    @TableField(exist = false)
    private String submissionScore;

    @TableField(exist = false)
    private String submissionComment;

    @TableField(exist = false)
    private LocalDateTime submittedAt;

    @TableField(exist = false)
    private LocalDateTime reviewedAt;
}
