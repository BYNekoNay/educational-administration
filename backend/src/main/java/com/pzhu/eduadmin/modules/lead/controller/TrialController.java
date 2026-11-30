package com.pzhu.eduadmin.modules.lead.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.lead.dto.ParentTrialRequest;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.lead.service.TrialService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 试听预约（V19）：管理端状态机 + 家长 H5 提交/查询/取消 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TrialController {

    private final TrialService trialService;

    // ---- 管理端 ----

    @GetMapping("/edu/trials")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    public Result<PageResult<TrialBooking>> page(PageQuery query,
                                                 @RequestParam(required = false) Integer status,
                                                 @RequestParam(required = false) Long courseId) {
        return Result.success(PageResult.of(trialService.pageTrials(
                (int) query.getPageNum(), (int) query.getPageSize(),
                status, courseId, query.getKeyword())));
    }

    @PostMapping("/edu/trials")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:lead-trial"})
    public Result<TrialBooking> create(@RequestBody TrialBooking booking) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(trialService.createTrial(booking, operatorId));
    }

    /** 确认试听：0→1，可绑定排课课次；推进线索→2；通知家长 */
    @PutMapping("/edu/trials/{id}/confirm")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:lead-trial"})
    public Result<TrialBooking> confirm(@PathVariable Long id,
                                        @RequestParam(required = false) Long scheduleId) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(trialService.confirmTrial(id, scheduleId, operatorId));
    }

    /** 试听签到：1→2，记录反馈与签到时间；推进线索→3 */
    @PutMapping("/edu/trials/{id}/check-in")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:lead-trial"})
    public Result<TrialBooking> checkIn(@PathVariable Long id,
                                        @RequestParam(required = false) String feedback) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(trialService.checkInTrial(id, feedback, operatorId));
    }

    @PutMapping("/edu/trials/{id}/no-show")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:lead-trial"})
    public Result<TrialBooking> noShow(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(trialService.noShowTrial(id, operatorId));
    }

    @PutMapping("/edu/trials/{id}/cancel")
    @RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
    @RequirePermission({"menu:lead-trial"})
    public Result<TrialBooking> cancel(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(trialService.cancelTrial(id, operatorId));
    }

    // ---- 家长 H5 ----

    /** 家长提交试听预约：自动创建/关联线索（线上H5来源），status=0 待确认 */
    @PostMapping("/parent/trials")
    @RequireRole("PARENT")
    public Result<TrialBooking> parentCreate(@Valid @RequestBody ParentTrialRequest request) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(trialService.parentCreateTrial(parentUserId, request));
    }

    /** 家长查询自己提交的试听预约（含确认后课次信息） */
    @GetMapping("/parent/trials")
    @RequireRole("PARENT")
    public Result<List<Map<String, Object>>> parentList() {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(trialService.getParentTrials(parentUserId));
    }

    /** 家长取消自己尚未试听（0/1）的预约 */
    @PutMapping("/parent/trials/{id}/cancel")
    @RequireRole("PARENT")
    public Result<TrialBooking> parentCancel(@PathVariable Long id) {
        Long parentUserId = CurrentUserHolder.get().getUserId();
        return Result.success(trialService.parentCancelTrial(parentUserId, id));
    }
}
