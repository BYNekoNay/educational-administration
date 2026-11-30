package com.pzhu.eduadmin.modules.learning.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 教师批改作业请求体（POST /api/teacher/homeworks/{id}/submissions/{studentId}/review） */
@Data
public class HomeworkReviewRequest {

    /** 评分或等级（95 / A / B+），二选一至少留一个：评分或评语 */
    @Size(max = 20, message = "评分长度不能超过20")
    private String score;

    @Size(max = 500, message = "批改评语长度不能超过500")
    private String teacherComment;
}
