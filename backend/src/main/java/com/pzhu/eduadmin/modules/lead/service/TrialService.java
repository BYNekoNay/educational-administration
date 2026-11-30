package com.pzhu.eduadmin.modules.lead.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.lead.dto.ParentTrialRequest;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;

import java.util.List;
import java.util.Map;

public interface TrialService {

    /** 管理端分页筛选（status/courseId/keyword：学员名/家长名/电话） */
    Page<TrialBooking> pageTrials(int pageNum, int pageSize, Integer status, Long courseId, String keyword);

    /** 管理端直接为线索/潜客预约试听（status=0） */
    TrialBooking createTrial(TrialBooking booking, Long operatorId);

    /** 确认试听：CAS 0→1，可绑定排课课次；推进关联线索 → 2 已约试听；通知家长 */
    TrialBooking confirmTrial(Long id, Long scheduleId, Long operatorId);

    /** 试听签到：CAS 1→2，记录反馈与 checked_in_at；推进关联线索 → 3 已试听 */
    TrialBooking checkInTrial(Long id, String feedback, Long operatorId);

    /** 标记爽约：CAS 1→3 */
    TrialBooking noShowTrial(Long id, Long operatorId);

    /** 取消（管理端）：CAS 0/1→4；通知家长 */
    TrialBooking cancelTrial(Long id, Long operatorId);

    /** 家长 H5 提交试听：自动创建/关联线索（source_channel=1）+ booking(status=0) */
    TrialBooking parentCreateTrial(Long parentUserId, ParentTrialRequest request);

    /** 家长查自己提交的试听预约（含课程名与确认后课次信息） */
    List<Map<String, Object>> getParentTrials(Long parentUserId);

    /** 家长取消自己尚未试听（0/1）的预约（归属强校验） */
    TrialBooking parentCancelTrial(Long parentUserId, Long id);
}
