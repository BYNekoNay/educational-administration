package com.pzhu.eduadmin.modules.lead.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.lead.dto.LeadConvertRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadFollowUp;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.mapper.LeadFollowUpMapper;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 潜客线索服务（V19）。
 *
 * <p>状态机：0 新线索 →(跟进)→ 1 跟进中 →(确认试听)→ 2 已约试听 →(到店)→ 3 已试听
 * →(转正)→ 4 已转化；任意未转化状态可关闭为 5。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LeadServiceImpl implements LeadService {

    private final LeadInfoMapper leadInfoMapper;
    private final LeadFollowUpMapper leadFollowUpMapper;
    private final StudentMapper studentMapper;
    private final EnrollmentMapper enrollmentMapper;
    private final EntityNameResolver nameResolver;
    private final UserMapper userMapper;
    private final OperationLogService operationLogService;

    private static final int STATUS_NEW = 0;
    private static final int STATUS_FOLLOWING = 1;
    private static final int STATUS_BOOKED = 2;
    private static final int STATUS_VISITED = 3;
    private static final int STATUS_CONVERTED = 4;
    private static final int STATUS_CLOSED = 5;

    @Override
    public Page<LeadInfo> pageLeads(int pageNum, int pageSize, Integer status, Integer sourceChannel,
                                    Long courseId, String keyword, Boolean followUpDue) {
        LambdaQueryWrapper<LeadInfo> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(LeadInfo::getStatus, status);
        }
        if (sourceChannel != null) {
            wrapper.eq(LeadInfo::getSourceChannel, sourceChannel);
        }
        if (courseId != null) {
            wrapper.eq(LeadInfo::getInterestedCourseId, courseId);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(LeadInfo::getStudentName, keyword)
                    .or().like(LeadInfo::getParentName, keyword)
                    .or().like(LeadInfo::getParentPhone, keyword));
        }
        if (Boolean.TRUE.equals(followUpDue)) {
            wrapper.in(LeadInfo::getStatus, List.of(STATUS_NEW, STATUS_FOLLOWING, STATUS_BOOKED, STATUS_VISITED))
                    .le(LeadInfo::getNextFollowUpAt, LocalDate.now().atTime(23, 59, 59))
                    .orderByAsc(LeadInfo::getNextFollowUpAt);
        } else {
            wrapper.orderByDesc(LeadInfo::getId);
        }
        Page<LeadInfo> page = leadInfoMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        populateNames(page.getRecords());
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LeadInfo createLead(LeadInfo lead, Long operatorId) {
        // 受控字段剥离：id/状态/转化回填只由专门动作写入
        lead.setId(null);
        lead.setStatus(STATUS_NEW);
        lead.setConvertedStudentId(null);
        lead.setConvertedEnrollmentId(null);
        if (lead.getSourceChannel() == null) {
            lead.setSourceChannel(4);
        }
        if (lead.getAdvisorUserId() == null && operatorId != null) {
            lead.setAdvisorUserId(operatorId);
        }
        leadInfoMapper.insert(lead);
        return lead;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LeadInfo updateLead(Long id, LeadInfo lead) {
        LeadInfo existing = leadInfoMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "线索不存在");
        }
        // 只允许编辑基本信息；status/converted_*/source 频道由专门动作维护
        lead.setId(id);
        lead.setStatus(null);
        lead.setConvertedStudentId(null);
        lead.setConvertedEnrollmentId(null);
        lead.setCreatedAt(null);
        lead.setUpdatedAt(null);
        leadInfoMapper.updateById(lead);
        return leadInfoMapper.selectById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LeadInfo closeLead(Long id, Long operatorId) {
        LeadInfo existing = leadInfoMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "线索不存在");
        }
        // CAS：未转化未关闭（0/1/2/3）→ 5 已关闭
        int updated = leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, id)
                .in(LeadInfo::getStatus, List.of(STATUS_NEW, STATUS_FOLLOWING, STATUS_BOOKED, STATUS_VISITED))
                .set(LeadInfo::getStatus, STATUS_CLOSED));
        if (updated == 0) {
            throw new BusinessException(409, "线索已转化或已关闭，无法重复操作");
        }
        return leadInfoMapper.selectById(id);
    }

    @Override
    public List<LeadFollowUp> listFollowUps(Long leadId) {
        if (leadInfoMapper.selectById(leadId) == null) {
            throw new BusinessException(404, "线索不存在");
        }
        return leadFollowUpMapper.selectList(new LambdaQueryWrapper<LeadFollowUp>()
                .eq(LeadFollowUp::getLeadId, leadId)
                .orderByDesc(LeadFollowUp::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LeadFollowUp addFollowUp(Long leadId, LeadFollowUp followUp, Long operatorId) {
        LeadInfo lead = leadInfoMapper.selectById(leadId);
        if (lead == null) {
            throw new BusinessException(404, "线索不存在");
        }
        if (!StringUtils.hasText(followUp.getContent())) {
            throw new BusinessException(400, "跟进内容不能为空");
        }
        followUp.setId(null);
        followUp.setLeadId(leadId);
        followUp.setOperatorId(operatorId);
        if (followUp.getFollowMethod() == null) {
            followUp.setFollowMethod(1);
        }
        leadFollowUpMapper.insert(followUp);
        // 新线索自动推进：0 → 1 跟进中（CAS），并同步下次跟进时间（request 值，可空=清除）
        leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, leadId)
                .eq(LeadInfo::getStatus, STATUS_NEW)
                .set(LeadInfo::getStatus, STATUS_FOLLOWING));
        leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, leadId)
                .set(LeadInfo::getNextFollowUpAt, followUp.getNextFollowUpAt()));
        return followUp;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> convertLead(Long id, LeadConvertRequest request, Long operatorId) {
        LeadInfo lead = leadInfoMapper.selectById(id);
        if (lead == null) {
            throw new BusinessException(404, "线索不存在");
        }
        if (Boolean.TRUE.equals(request.getCreateEnrollment())
                && (lead.getInterestedCourseId() == null)) {
            throw new BusinessException(400, "该线索未设置意向课程，无法同步创建报名");
        }
        // 1. CAS：status ∈ {0,1,2,3} → 4，防并发重复转正（两个顾问同时点转正只有一个成功）
        int casRows = leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, id)
                .in(LeadInfo::getStatus, List.of(STATUS_NEW, STATUS_FOLLOWING, STATUS_BOOKED, STATUS_VISITED))
                .set(LeadInfo::getStatus, STATUS_CONVERTED));
        if (casRows == 0) {
            throw new BusinessException(409, "该线索已转化或已关闭，无法重复转正");
        }
        // 2. 创建正式学员（在读）
        Student student = new Student();
        student.setName(lead.getStudentName());
        student.setContactPhone(lead.getParentPhone());
        student.setStatus(1);
        try {
            studentMapper.insert(student);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "学员创建冲突，请重试");
        }
        // 3. 可选：同步创建待审核报名（关联意向课程；家长正式报名后再绑定归属）
        Long enrollmentId = null;
        if (Boolean.TRUE.equals(request.getCreateEnrollment())) {
            Enrollment enrollment = new Enrollment();
            enrollment.setStudentId(student.getId());
            enrollment.setParentUserId(operatorId != null ? operatorId : 0L);
            enrollment.setCourseId(lead.getInterestedCourseId());
            enrollment.setClassId(request.getClassId());
            enrollment.setStatus(1); // 待审核
            try {
                enrollmentMapper.insert(enrollment);
                enrollmentId = enrollment.getId();
            } catch (DuplicateKeyException e) {
                throw new BusinessException(409, "报名创建冲突，请重试");
            }
        }
        // 4. 回填转化结果（status 已在 CAS 中置 4）
        leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, id)
                .set(LeadInfo::getConvertedStudentId, student.getId())
                .set(LeadInfo::getConvertedEnrollmentId, enrollmentId));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("leadId", id);
        result.put("studentId", student.getId());
        result.put("enrollmentId", enrollmentId);
        try {
            operationLogService.log("潜客管理", "线索转正（学员=" + student.getName()
                    + "，线索id=" + id + "）", "LEAD", id);
        } catch (Exception e) {
            log.warn("线索转正操作日志写入失败: {}", e.getMessage());
        }
        return result;
    }

    private void populateNames(List<LeadInfo> leads) {
        if (leads == null || leads.isEmpty()) {
            return;
        }
        Set<Long> advisorIds = leads.stream().map(LeadInfo::getAdvisorUserId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> advisorNames = advisorIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(advisorIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u.getRealName() != null
                                ? u.getRealName() : u.getUsername(), (a, b) -> a));
        for (LeadInfo lead : leads) {
            if (lead.getInterestedCourseId() != null) {
                lead.setCourseName(nameResolver.getCourseName(lead.getInterestedCourseId()));
            }
            if (lead.getAdvisorUserId() != null) {
                lead.setAdvisorName(advisorNames.get(lead.getAdvisorUserId()));
            }
        }
    }
}
