package com.pzhu.eduadmin.modules.lead.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 线索跟进记录（V19） */
@Data
@TableName("lead_follow_up")
public class LeadFollowUp {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long leadId;

    /** 跟进人 */
    private Long operatorId;

    /** 1-电话，2-微信，3-到店，4-其他 */
    private Integer followMethod;

    private String content;

    /** 下次跟进时间 */
    private LocalDateTime nextFollowUpAt;

    private LocalDateTime createdAt;
}
