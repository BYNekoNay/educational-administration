package com.pzhu.eduadmin.modules.attendance.controller;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu")
@RequiredArgsConstructor
@RequirePermission({"menu:attendance"})
public class AdminLeaveRequestController {

    private final LeaveRequestService leaveRequestService;
    private final ParentNotifyService parentNotifyService;

    @GetMapping("/leave-requests")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<LeaveRequest>> list(PageQuery query) {
        return Result.success(PageResult.of(leaveRequestService.pageAll(
                (int) query.getPageNum(), (int) query.getPageSize(), query.getKeyword())));
    }

    @PutMapping("/leave-requests/{id}/audit")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<LeaveRequest> audit(@PathVariable Long id,
                                      @RequestParam Integer status,
                                      @RequestParam(required = false) String remark) {
        if (status != 2 && status != 3) {
            throw new BusinessException(400, "审核状态仅支持 2-通过 或 3-驳回");
        }
        LoginUser loginUser = CurrentUserHolder.get();
        LeaveRequest audited = leaveRequestService.audit(id, status, loginUser.getUserId(), remark);
        // 审核事务已提交（audit 为 @Transactional，返回即 commit），通知提交请假的家长；失败仅记日志
        parentNotifyService.notifyLeaveAudit(audited);
        return Result.success(audited);
    }

    @PutMapping("/leave-requests/{id}/revoke")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<LeaveRequest> revoke(@PathVariable Long id,
                                       @RequestBody(required = false) java.util.Map<String, Object> body) {
        Object reasonObj = body != null ? body.get("reason") : null;
        String reason = reasonObj != null ? reasonObj.toString().trim() : null;
        if (reason == null || reason.isEmpty()) {
            throw new BusinessException(400, "撤销原因不能为空");
        }
        if (reason.length() > 200) {
            throw new BusinessException(400, "撤销原因不能超过200字");
        }
        LoginUser loginUser = CurrentUserHolder.get();
        return Result.success(leaveRequestService.revokeApproval(id, loginUser.getUserId(), reason));
    }
}
