package com.pzhu.eduadmin.modules.student.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 同课程转班请求体（POST /api/edu/students/{id}/transfer-class） */
@Data
public class TransferRequest {

    /** 原班级 ID；学员仅在唯一班级在班时可省略（后端自动选定），多班在学必须指定 */
    private Long fromClassId;

    @NotNull(message = "目标班级ID不能为空")
    private Long toClassId;

    @Size(max = 255, message = "转班原因长度不能超过255")
    private String reason;
}
