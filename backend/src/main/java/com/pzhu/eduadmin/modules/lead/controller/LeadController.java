package com.pzhu.eduadmin.modules.lead.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.PageQuery;
import com.pzhu.eduadmin.common.PageResult;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.lead.dto.LeadConvertRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadFollowUp;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.service.LeadService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.RequireRole;
import com.pzhu.eduadmin.security.RequirePermission;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 潜客线索管理（V19）：筛选、新增/编辑、跟进、关闭、一键转正 */
@RestController
@RequestMapping("/api/edu/leads")
@RequiredArgsConstructor
@RequireRole({"SUPER_ADMIN", "EDU_ADMIN"})
public class LeadController {

    private final LeadService leadService;

    @GetMapping
    public Result<PageResult<LeadInfo>> page(PageQuery query,
                                             @RequestParam(required = false) Integer status,
                                             @RequestParam(required = false) Integer sourceChannel,
                                             @RequestParam(required = false) Long courseId,
                                             @RequestParam(required = false) Boolean followUpDue) {
        return Result.success(PageResult.of(leadService.pageLeads(
                (int) query.getPageNum(), (int) query.getPageSize(),
                status, sourceChannel, courseId, query.getKeyword(), followUpDue)));
    }

    @PostMapping
    @RequirePermission({"menu:lead-trial"})
    public Result<LeadInfo> create(@RequestBody LeadInfo lead) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(leadService.createLead(lead, operatorId));
    }

    @PutMapping("/{id}")
    @RequirePermission({"menu:lead-trial"})
    public Result<LeadInfo> update(@PathVariable Long id, @RequestBody LeadInfo lead) {
        return Result.success(leadService.updateLead(id, lead));
    }

    @PutMapping("/{id}/close")
    @RequirePermission({"menu:lead-trial"})
    public Result<LeadInfo> close(@PathVariable Long id) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(leadService.closeLead(id, operatorId));
    }

    @GetMapping("/{id}/follow-ups")
    public Result<List<LeadFollowUp>> followUps(@PathVariable Long id) {
        return Result.success(leadService.listFollowUps(id));
    }

    @PostMapping("/{id}/follow-ups")
    @RequirePermission({"menu:lead-trial"})
    public Result<LeadFollowUp> addFollowUp(@PathVariable Long id, @RequestBody LeadFollowUp followUp) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(leadService.addFollowUp(id, followUp, operatorId));
    }

    /** 一键转正：创建正式学员（可选同步待审核报名），防并发重复转正 */
    @PostMapping("/{id}/convert")
    @RequirePermission({"menu:lead-trial"})
    public Result<Map<String, Object>> convert(@PathVariable Long id,
                                               @Valid @RequestBody LeadConvertRequest request) {
        Long operatorId = CurrentUserHolder.get() != null ? CurrentUserHolder.get().getUserId() : null;
        return Result.success(leadService.convertLead(id, request, operatorId));
    }
}
