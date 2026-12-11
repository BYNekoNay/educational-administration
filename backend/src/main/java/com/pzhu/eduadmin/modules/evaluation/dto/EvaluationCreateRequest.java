package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

/** 家长提交评价。 */
@Data
public class EvaluationCreateRequest {

    /** 1-课次评价，2-课程/教师评价 */
    private Integer evaluationType;

    private Long studentId;

    private Long lessonId;

    private Long courseId;

    private Long teacherId;

    /** 1-5 星 */
    private Integer rating;

    private String content;
}
