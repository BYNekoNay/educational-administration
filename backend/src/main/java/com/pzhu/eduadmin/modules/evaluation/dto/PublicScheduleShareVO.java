package com.pzhu.eduadmin.modules.evaluation.dto;

import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 免登录分享的脱敏课表。 */
@Data
public class PublicScheduleShareVO {

    private String studentName;

    private String contactPhone;

    private LocalDateTime expireTime;

    private List<ScheduleLesson> lessons;
}
