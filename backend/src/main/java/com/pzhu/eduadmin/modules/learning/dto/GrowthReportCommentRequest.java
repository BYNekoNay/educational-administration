package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 保存教师总评请求体（PUT /api/teacher/growth-reports/{id}/comment） */
@Data
public class GrowthReportCommentRequest {

    @Size(max = 1000, message = "总评长度不能超过1000")
    private String comment;
}
