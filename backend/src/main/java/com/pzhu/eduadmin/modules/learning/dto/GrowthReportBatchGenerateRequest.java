package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/** 批量生成阶段成长报告请求体（POST /api/teacher/growth-reports/batch-generate） */
@Data
public class GrowthReportBatchGenerateRequest {

    @NotEmpty(message = "学员ID列表不能为空")
    private List<Long> studentIds;

    /** 评语模板内容，非空时写入报告总评（teacher_comment） */
    private String template;

    /** 1-月度，2-学期；不传默认 1（月度），与单条生成接口的 periodType 对齐 */
    private Integer periodType;

    @NotNull(message = "周期开始日不能为空")
    private LocalDate periodStart;

    @NotNull(message = "周期结束日不能为空")
    private LocalDate periodEnd;
}
