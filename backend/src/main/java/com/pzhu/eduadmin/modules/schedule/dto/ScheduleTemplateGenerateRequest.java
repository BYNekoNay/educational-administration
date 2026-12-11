package com.pzhu.eduadmin.modules.schedule.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 排课模板批量生成请求与结果。 */
public class ScheduleTemplateGenerateRequest {

    private LocalDate startDate;

    private LocalDate endDate;

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }

    @Data
    public static class GenerateResult {
        private int created;
        private int skipped;
        private List<Conflict> conflicts = new ArrayList<>();
    }

    @Data
    public static class Conflict {
        private LocalDate date;
        private String time;
        private String reason;
    }
}
