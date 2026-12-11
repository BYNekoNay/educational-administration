package com.pzhu.eduadmin.modules.student.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.student.dto.MakeupCreateRequest;
import com.pzhu.eduadmin.modules.student.dto.MakeupVO;
import com.pzhu.eduadmin.modules.student.service.MakeupService;
import com.pzhu.eduadmin.modules.student.service.StudentService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 补课安排（V18）：管理端 CRUD + 家长端查询（含学籍异动查询）。
 * 通知在事务提交后（service 方法返回即 commit）发送，失败仅记日志。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MakeupController {

    private final MakeupService makeupService;
    private final StudentService studentService;
    private final ParentNotifyService parentNotifyService;

    // ---- 管理端 ----

    @GetMapping("/edu/makeups")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<MakeupVO>> page(PageQuery query,
                                             @RequestParam(required = false) Long studentId,
                                             @RequestParam(required = false) Long courseId,
                                             @RequestParam(required = false) Integer status) {
        return Result.success(PageResult.of(makeupService.pageMakeups(
                (int) query.getPageNum(), (int) query.getPageSize(), studentId, courseId, status)));
    }

    /** 根据已批准请假筛选同课程未来可插班课次 */
    @GetMapping("/edu/makeups/candidates")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<List<MakeupVO>> candidates(@RequestParam Long leaveRequestId) {
        return Result.success(makeupService.candidates(leaveRequestId));
    }

    @PostMapping("/edu/makeups")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<MakeupVO> create(@Valid @RequestBody MakeupCreateRequest request) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        MakeupVO vo = makeupService.createMakeup(request, operatorId);
        parentNotifyService.notifyMakeup(vo, false);
        return Result.success(vo);
    }

    @PutMapping("/edu/makeups/{id}/complete")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<MakeupVO> complete(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(makeupService.completeMakeup(id, operatorId));
    }

    @PutMapping("/edu/makeups/{id}/uncomplete")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<MakeupVO> uncomplete(@PathVariable Long id,
                                       @RequestBody(required = false) java.util.Map<String, Object> body) {
        Object reasonObj = body != null ? body.get("reason") : null;
        String reason = reasonObj != null ? reasonObj.toString().trim() : null;
        if (reason == null || reason.isEmpty()) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能为空");
        }
        if (reason.length() > 200) {
            throw new com.pzhu.eduadmin.common.BusinessException(400, "撤销原因不能超过200字");
        }
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(makeupService.revokeComplete(id, operatorId, reason));
    }

    @PutMapping("/edu/makeups/{id}/cancel")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<MakeupVO> cancel(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        MakeupVO vo = makeupService.cancelMakeup(id, operatorId);
        parentNotifyService.notifyMakeup(vo, true);
        return Result.success(vo);
    }

    // ---- 家长端 ----

    @GetMapping("/parent/students/{studentId}/makeups")
    @RequireRole("PARENT")
    public Result<List<MakeupVO>> parentMakeups(@PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(makeupService.getParentMakeups(parentUserId, studentId));
    }

    /** 孩子的学籍异动记录（停课/复课/转班），校验家长-学员绑定归属 */
    @GetMapping("/parent/students/{studentId}/status-logs")
    @RequireRole("PARENT")
    public Result<List<com.pzhu.eduadmin.modules.student.entity.StudentStatusLog>> parentStatusLogs(
            @PathVariable Long studentId) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(studentService.getParentStatusLogs(parentUserId, studentId));
    }
}
