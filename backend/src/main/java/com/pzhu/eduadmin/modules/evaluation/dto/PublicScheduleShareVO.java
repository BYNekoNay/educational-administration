package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 免登录分享的脱敏课表（INC-44：课次改为字段白名单视图，不再直接回 ScheduleLesson 实体）。 */
@Data
public class PublicScheduleShareVO {

    private String studentName;

    private String contactPhone;

    private LocalDateTime expireTime;

    private List<PublicScheduleItem> lessons;
}