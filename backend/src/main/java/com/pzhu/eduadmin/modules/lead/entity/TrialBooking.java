package com.pzhu.eduadmin.modules.lead.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 试听预约（V19）：0-待确认，1-已确认，2-已到店试听，3-爽约，4-已取消。
 * 家长 H5 提交时记录 parent_user_id 并自动创建/关联潜客线索（source_channel=1）。
 */
@Data
@TableName("trial_booking")
public class TrialBooking {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联潜客线索（自动创建/关联） */
    private Long leadId;

    /** 家长H5提交时记录，可空（管理端代约） */
    private Long parentUserId;

    private String studentName;

    private String parentName;

    private String parentPhone;

    private Long courseId;

    /** 教务确认时关联的排课课次，可空 */
    private Long scheduleId;

    /** 期望试听日期 */
    private LocalDate preferredDate;

    private Integer status;

    /** 试听反馈 */
    private String feedback;

    /** 教务操作人 */
    private Long operatorId;

    /** 到店签到时间 */
    private LocalDateTime checkedInAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
