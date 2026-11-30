package com.pzhu.eduadmin.modules.schedule.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.schedule.dto.AffectedLessonVO;
import com.pzhu.eduadmin.modules.schedule.dto.LeaveDispatchResult;
import com.pzhu.eduadmin.modules.schedule.dto.TeacherLeaveDispatchRequest;
import com.pzhu.eduadmin.modules.schedule.entity.TeacherLeave;
import com.pzhu.eduadmin.modules.schedule.service.TeacherLeaveService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 教师请假审批（V22）：教务审批时实时重查受影响课次并批量指定代课教师。
 *
 * <p>部分成功/部分跳过属于正常业务结果，统一返回 HTTP 200 + 三段式统计，
 * 严禁用 409 吞掉已落库的代课安排。</p>
 */
@RestController
@RequestMapping("/api/edu/teacher-leaves")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
@RequirePermission("menu:teacher-leave")
public class EduTeacherLeaveController {

    private final TeacherLeaveService teacherLeaveService;

    @GetMapping
    public Result<PageResult<TeacherLeave>> page(PageQuery query,
                                                 @RequestParam(required = false) Integer status,
                                                 @RequestParam(required = false) Long teacherId) {
        return Result.success(PageResult.of(teacherLeaveService.page(
                (int) query.getPageNum(), (int) query.getPageSize(), status, teacherId)));
    }

    @GetMapping("/{id}/affected-lessons")
    public Result<List<AffectedLessonVO>> affectedLessons(@PathVariable Long id) {
        return Result.success(teacherLeaveService.affectedLessons(id));
    }

    @PostMapping("/{id}/approve")
    public Result<LeaveDispatchResult> approve(@PathVariable Long id,
                                               @Valid @RequestBody TeacherLeaveDispatchRequest request) {
        return Result.success(teacherLeaveService.approve(id, request,
                CurrentUserHolder.get().getUserId()));
    }

    @PostMapping("/{id}/dispatch")
    public Result<LeaveDispatchResult> dispatch(@PathVariable Long id,
                                                @Valid @RequestBody TeacherLeaveDispatchRequest request) {
        return Result.success(teacherLeaveService.dispatch(id, request,
                CurrentUserHolder.get().getUserId()));
    }

    @PutMapping("/{id}/reject")
    public Result<TeacherLeave> reject(@PathVariable Long id,
                                       @RequestParam(required = false) String remark) {
        return Result.success(teacherLeaveService.reject(id,
                CurrentUserHolder.get().getUserId(), remark));
    }
}
