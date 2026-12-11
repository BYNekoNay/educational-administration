package com.pzhu.eduadmin.modules.schedule.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 新建/编辑排课模板。 */
@Data
public class ScheduleTemplateRequest {

    private String templateName;

    private Long classId;

    private String remark;

    private List<Item> items;

    @Data
    public static class Item {
        /** 1-周一...7-周日 */
        private Integer weekday;
        private Long periodId;
        private Integer periodCount;
        private LocalTime startTime;
        private LocalTime endTime;
        private Long teacherId;
        private Long classroomId;
    }
}
