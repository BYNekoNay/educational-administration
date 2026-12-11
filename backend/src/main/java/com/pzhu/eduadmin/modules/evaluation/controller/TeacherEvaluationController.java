package com.pzhu.eduadmin.modules.evaluation.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.evaluation.dto.TeacherEvaluationSummaryVO;
import com.pzhu.eduadmin.modules.evaluation.service.LessonEvaluationService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/teacher/evaluations")
@RequiredArgsConstructor
@RequireRole("TEACHER")
public class TeacherEvaluationController {

    private final LessonEvaluationService evaluationService;

    @GetMapping("/summary")
    public Result<TeacherEvaluationSummaryVO> summary() {
        return Result.success(evaluationService.teacherSummary(CurrentUserHolder.get().getUserId()));
    }
}
