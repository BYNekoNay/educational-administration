package com.pzhu.eduadmin.modules.evaluation.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.evaluation.dto.EvaluationReplyRequest;
import com.pzhu.eduadmin.modules.evaluation.entity.LessonEvaluation;
import com.pzhu.eduadmin.modules.evaluation.service.LessonEvaluationService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu/evaluations")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
@RequirePermission({"menu:evaluation"})
public class AdminEvaluationController {

    private final LessonEvaluationService evaluationService;

    @GetMapping
    public Result<PageResult<LessonEvaluation>> list(
            PageQuery query,
            @RequestParam(required = false) Integer evaluationType,
            @RequestParam(required = false) Integer rating,
            @RequestParam(required = false) Long teacherId,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Boolean replied) {
        return Result.success(PageResult.of(evaluationService.pageAdmin(
                (int) query.getPageNum(), (int) query.getPageSize(),
                evaluationType, rating, teacherId, courseId, status, replied, query.getKeyword())));
    }

    @PostMapping("/{id}/reply")
    public Result<LessonEvaluation> reply(@PathVariable Long id, @RequestBody EvaluationReplyRequest request) {
        return Result.success(evaluationService.reply(id,
                request != null ? request.getReply() : null,
                CurrentUserHolder.get().getUserId()));
    }

    @PutMapping("/{id}/status")
    public Result<LessonEvaluation> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        return Result.success(evaluationService.setStatus(id, status));
    }
}
