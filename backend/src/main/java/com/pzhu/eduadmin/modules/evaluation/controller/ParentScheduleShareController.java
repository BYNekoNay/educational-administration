package com.pzhu.eduadmin.modules.evaluation.controller;

import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.evaluation.dto.ScheduleShareCreateRequest;
import com.pzhu.eduadmin.modules.evaluation.entity.ScheduleShare;
import com.pzhu.eduadmin.modules.evaluation.service.ScheduleShareService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/parent/schedule-shares")
@RequiredArgsConstructor
@RequireRole("PARENT")
public class ParentScheduleShareController {

    private final ScheduleShareService shareService;

    @GetMapping
    public Result<List<ScheduleShare>> list(@RequestParam(required = false) Long studentId) {
        return Result.success(shareService.listMine(
                CurrentUserHolder.get().getUserId(), studentId));
    }

    @PostMapping
    public Result<ScheduleShare> create(@RequestBody ScheduleShareCreateRequest request) {
        return Result.success(shareService.create(
                CurrentUserHolder.get().getUserId(), request));
    }

    @PutMapping("/{id}/revoke")
    public Result<ScheduleShare> revoke(@PathVariable Long id) {
        return Result.success(shareService.revoke(CurrentUserHolder.get().getUserId(), id));
    }
}
