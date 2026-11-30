package com.pzhu.eduadmin.modules.schedule.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveCreateRequest;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.service.TeacherLeaveService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 教师请假（V22）：教师提交/查询/撤销本人请假。 */
@RestController
@RequestMapping("/api/teacher/leaves")
@RequiredArgsConstructor
public class TeacherLeaveController {

    private final TeacherLeaveService teacherLeaveService;

    @PostMapping
    @RequireRole("TEACHER")
    public Result<TeacherLeave> create(@Valid @RequestBody TeacherLeaveCreateRequest request) {
        return Result.success(teacherLeaveService.create(request,
                CurrentUserHolder.get().getUserId()));
    }

    @GetMapping
    @RequireRole("TEACHER")
    public Result<PageResult<TeacherLeave>> myLeaves(PageQuery query) {
        return Result.success(PageResult.of(teacherLeaveService.pageByTeacher(
                CurrentUserHolder.get().getUserId(),
                (int) query.getPageNum(), (int) query.getPageSize())));
    }

    @PutMapping("/{id}/cancel")
    @RequireRole("TEACHER")
    public Result<TeacherLeave> cancel(@PathVariable Long id) {
        return Result.success(teacherLeaveService.cancel(id, CurrentUserHolder.get().getUserId()));
    }
}
