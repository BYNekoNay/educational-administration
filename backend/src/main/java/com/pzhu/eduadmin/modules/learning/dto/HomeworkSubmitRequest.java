package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 家长提交/修改作业请求体（POST /api/parent/homeworks/{id}/submit） */
@Data
public class HomeworkSubmitRequest {

    /** 提交作业的学员（家长可能绑定多名学员） */
    @NotNull(message = "学员ID不能为空")
    private Long studentId;

    @Size(max = 1000, message = "提交内容长度不能超过1000")
    private String content;

    /** 附件路径列表（须为 /api/files/ 下发的受保护文件路径，最多 9 个） */
    @Size(max = 9, message = "附件最多 9 个")
    private List<String> attachmentUrls;
}
