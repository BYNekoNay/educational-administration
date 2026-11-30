package com.pzhu.eduadmin.modules.lead.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 潜客线索（V19）：0-新线索，1-跟进中，2-已约试听，3-已试听，4-已转化，5-已关闭。
 * 状态推进：跟进自动 0→1；试听确认/到店联动 2/3；一键转正 4；关闭流失 5。
 */
@Data
@TableName("lead_info")
public class LeadInfo {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String studentName;

    private String parentName;

    private String parentPhone;

    private String ageOrGrade;

    /** 意向课程 */
    private Long interestedCourseId;

    /** 1-线上H5，2-老生转介绍，3-自然进店，4-其他 */
    private Integer sourceChannel;

    private Integer status;

    /** 负责顾问（课程顾问/教务） */
    private Long advisorUserId;

    /** 下次跟进时间 */
    private LocalDateTime nextFollowUpAt;

    /** 转化后正式学员ID */
    private Long convertedStudentId;

    /** 转化后报名记录ID */
    private Long convertedEnrollmentId;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    // ---- 展示名称（不持久化）----
    @TableField(exist = false)
    private String courseName;

    @TableField(exist = false)
    private String advisorName;
}
