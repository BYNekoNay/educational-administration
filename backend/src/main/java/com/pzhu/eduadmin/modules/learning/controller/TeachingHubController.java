package com.pzhu.eduadmin.modules.learning.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.learning.dto.TeachingHomeworkVO;
import com.pzhu.eduadmin.modules.learning.entity.ClassMoment;
import com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport;
import com.pzhu.eduadmin.modules.learning.service.TeachingHubService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 教学成果中心（V26）：全校作业巡检、课堂瞬间监管、成长报告监管。
 */
@RestController
@RequestMapping("/api/edu/teaching-hub")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
@RequirePermission("menu:teaching-hub")
public class TeachingHubController {

    private final TeachingHubService teachingHubService;

    @GetMapping("/homeworks")
    public Result<PageResult<TeachingHomeworkVO>> homeworks(
            PageQuery query,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) Long teacherId) {
        return Result.success(PageResult.of(teachingHubService.pageHomeworks(
                (int) query.getPageNum(), (int) query.getPageSize(),
                classId, courseId, teacherId, query.getKeyword())));
    }

    @GetMapping("/moments")
    public Result<PageResult<ClassMoment>> moments(
            PageQuery query,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long teacherId,
            @RequestParam(required = false) Integer status) {
        return Result.success(PageResult.of(teachingHubService.pageMoments(
                (int) query.getPageNum(), (int) query.getPageSize(), classId, teacherId, status)));
    }

    @PutMapping("/moments/{id}/hide")
    public Result<Void> hideMoment(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        teachingHubService.hideMoment(id, operatorId);
        return Result.success();
    }

    @GetMapping("/growth-reports")
    public Result<PageResult<StudentGrowthReport>> growthReports(
            PageQuery query,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer periodType,
            @RequestParam(required = false) Long studentId) {
        return Result.success(PageResult.of(teachingHubService.pageGrowthReports(
                (int) query.getPageNum(), (int) query.getPageSize(),
                status, periodType, studentId, query.getKeyword())));
    }
}
