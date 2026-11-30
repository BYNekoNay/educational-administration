package com.pzhu.eduadmin.modules.lead.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.lead.dto.LeadConvertRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadFollowUp;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;

import java.util.List;
import java.util.Map;

public interface LeadService {

    Page<LeadInfo> pageLeads(int pageNum, int pageSize, Integer status, Integer sourceChannel,
                             Long courseId, String keyword, Boolean followUpDue);

    LeadInfo createLead(LeadInfo lead, Long operatorId);

    /** 编辑基本信息；status 等受控字段剥离，状态只经专门动作推进 */
    LeadInfo updateLead(Long id, LeadInfo lead);

    /** 关闭流失线索：status ∈ {0,1,2,3} → 5（CAS） */
    LeadInfo closeLead(Long id, Long operatorId);

    /** 跟进记录时间线（倒序） */
    List<LeadFollowUp> listFollowUps(Long leadId);

    /**
     * 新增跟进：写记录；线索若为 0 新线索自动推进至 1 跟进中（CAS），
     * 并同步 next_follow_up_at（request 值可空 → 置 null 清除）。
     */
    LeadFollowUp addFollowUp(Long leadId, LeadFollowUp followUp, Long operatorId);

    /**
     * 一键转正：CAS 校验 status &lt; 4（未转化未关闭）防并发重复转正；
     * 同事务创建正式 student（可选同步创建待审核 enrollment），回填 status=4 与 converted_*。
     */
    Map<String, Object> convertLead(Long id, LeadConvertRequest request, Long operatorId);
}
