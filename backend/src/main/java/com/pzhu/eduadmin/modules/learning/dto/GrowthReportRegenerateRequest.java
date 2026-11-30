package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 重新生成统计快照请求体（POST /api/teacher/growth-reports/{id}/regenerate） */
@Data
public class GrowthReportRegenerateRequest {

    /** 期望的当前快照版本（CAS，防止并发覆盖） */
    @NotNull(message = "版本号不能为空")
    private Integer version;
}
