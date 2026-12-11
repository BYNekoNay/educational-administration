package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 家长创建课表分享链接。 */
@Data
public class ScheduleShareCreateRequest {

    private Long studentId;

    /** 有效期（小时），默认 24，范围 1-168 */
    private Integer expireHours;
}
