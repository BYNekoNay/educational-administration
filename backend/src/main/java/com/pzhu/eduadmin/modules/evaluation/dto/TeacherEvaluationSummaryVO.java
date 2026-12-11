package com.pzhu.eduadmin.modules.evaluation.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/** 教师端评价汇总。 */
@Data
public class TeacherEvaluationSummaryVO {

    private long total;
    private double averageRating;
    private Map<Integer, Long> distribution;
    private List<com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation> latest;
}
