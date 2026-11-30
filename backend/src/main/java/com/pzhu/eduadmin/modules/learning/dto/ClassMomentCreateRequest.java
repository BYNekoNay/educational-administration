package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 教师发布课堂瞬间请求体（POST /api/teacher/moments） */
@Data
public class ClassMomentCreateRequest {

    @NotNull(message = "班级ID不能为空")
    private Long classId;

    /** 关联课次（可空） */
    private Long lessonId;

    @Size(max = 500, message = "瞬间正文不能超过500字")
    private String content;

    /** 图片路径列表（最多 9 张，须为 /api/files/ 下发的受保护路径） */
    @Size(max = 9, message = "图片最多 9 张")
    private List<String> imageUrls;

    /** 客户端幂等键（防连点重复发布） */
    @Size(max = 64, message = "幂等键长度不能超过64")
    private String clientToken;
}
