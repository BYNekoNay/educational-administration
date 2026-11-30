package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;

/** 生成阶段成长报告请求体（POST /api/teacher/growth-reports） */
@Data
public class GrowthReportGenerateRequest {

    @NotNull(message = "学员ID不能为空")
    private Long studentId;

    /** 1-月度，2-学期 */
    @NotNull(message = "周期类型不能为空")
    private Integer periodType;

    @NotNull(message = "周期开始日不能为空")
    private LocalDate periodStart;

    @NotNull(message = "周期结束日不能为空")
    private LocalDate periodEnd;
}
