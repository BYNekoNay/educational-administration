package com.pzhu.eduadmin.modules.student.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 学员复课请求体（POST /api/edu/students/{id}/resume） */
@Data
public class ResumeRequest {

    @Size(max = 255, message = "复课原因长度不能超过255")
    private String reason;

    /**
     * 课时有效期顺延天数；不传时按停课天数自动计算（1~365 上限截断）。
     * 停课期间学员不计课时消耗，顺延仅作用于带有效期的课时账户。
     */
    @Min(value = 0, message = "顺延天数不能为负数")
    @Max(value = 365, message = "顺延天数不能超过365")
    private Integer extendDays;
}
