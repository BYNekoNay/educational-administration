package com.pzhu.eduadmin.modules.student.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/** 学员停课请求体（POST /api/edu/students/{id}/suspend） */
@Data
public class SuspendRequest {

    @NotBlank(message = "停课原因不能为空")
    @Size(max = 255, message = "停课原因长度不能超过255")
    private String reason;

    /** 停课开始日期（缺省为今天） */
    private LocalDate suspendDate;
}
