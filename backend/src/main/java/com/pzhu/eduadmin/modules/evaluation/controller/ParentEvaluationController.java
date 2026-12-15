package com.pzhu.eduadmin.modules.evaluation.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluableLessonVO;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluationCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation;
import com.pzhu.eduadmin.modules.evaluation.service.LessonEvaluationService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/parent/evaluations")
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentEvaluationController {

    private final LessonEvaluationService evaluationService;

    @GetMapping
    public Result<List<LessonEvaluation>> list(@RequestParam(required = false) Long studentId) {
        return Result.success(evaluationService.listMine(
                CurrentUserHolder.get().getUserId(), studentId));
    }

    @GetMapping("/evaluable-lessons")
    public Result<List<EvaluableLessonVO>> evaluableLessons(@RequestParam Long studentId) {
        return Result.success(evaluationService.evaluableLessons(
                CurrentUserHolder.get().getUserId(), studentId));
    }

    @GetMapping("/course-options")
    public Result<List<EvaluableLessonVO>> courseOptions(@RequestParam Long studentId) {
        return Result.success(evaluationService.courseOptions(
                CurrentUserHolder.get().getUserId(), studentId));
    }

    @PostMapping
    public Result<LessonEvaluation> create(@RequestBody EvaluationCreateRequest request) {
        return Result.success(evaluationService.create(
                CurrentUserHolder.get().getUserId(), request));
    }

    /** INC-58：家长可修改自己提交、且机构尚未回复的评价（评分/内容）。 */
    @PutMapping("/{id}")
    public Result<LessonEvaluation> update(@PathVariable Long id,
                                           @RequestBody EvaluationCreateRequest request) {
        return Result.success(evaluationService.updateMine(
                CurrentUserHolder.get().getUserId(), id, request));
    }
}
