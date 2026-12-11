package com.pzhu.eduadmin.modules.schedule.controller;

import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateGenerateRequest;
import com.pzhu.eduadmin.modules.schedule.dto.ScheduleTemplateRequest;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleTemplate;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleTemplateService;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/edu/schedule-templates")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
@RequirePermission({"menu:schedule-template", "menu:schedule"})
public class ScheduleTemplateController {

    private final ScheduleTemplateService scheduleTemplateService;

    @GetMapping
    public Result<PageResult<ScheduleTemplate>> list(PageQuery query,
                                                     @RequestParam(required = false) Integer status) {
        return Result.success(PageResult.of(scheduleTemplateService.page(
                (int) query.getPageNum(), (int) query.getPageSize(), query.getKeyword(), status)));
    }

    @GetMapping("/{id}")
    public Result<ScheduleTemplate> get(@PathVariable Long id) {
        return Result.success(scheduleTemplateService.get(id));
    }

    @PostMapping
    public Result<ScheduleTemplate> create(@RequestBody ScheduleTemplateRequest request) {
        return Result.success(scheduleTemplateService.create(request));
    }

    @PutMapping("/{id}")
    public Result<ScheduleTemplate> update(@PathVariable Long id, @RequestBody ScheduleTemplateRequest request) {
        return Result.success(scheduleTemplateService.update(id, request));
    }

    @PutMapping("/{id}/status")
    public Result<ScheduleTemplate> setStatus(@PathVariable Long id, @RequestParam Integer status) {
        return Result.success(scheduleTemplateService.setStatus(id, status));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        scheduleTemplateService.delete(id);
        return Result.success();
    }

    @PostMapping("/{id}/generate")
    public Result<ScheduleTemplateGenerateRequest.GenerateResult> generate(
            @PathVariable Long id, @RequestBody ScheduleTemplateGenerateRequest request) {
        return Result.success(scheduleTemplateService.generate(id, request));
    }
}
