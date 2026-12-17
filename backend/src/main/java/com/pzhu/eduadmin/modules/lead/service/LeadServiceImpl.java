package com.pzhu.eduadmin.modules.lead.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.lead.dto.LeadConvertRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadFollowUp;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.lead.mapper.LeadFollowUpMapper;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.dto.CreateUserRequest;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.UserService;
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
    private final EnrollmentService enrollmentService;
    private final TrialBookingMapper trialBookingMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final ParentNotifyService parentNotifyService;
    private final UserService userService;

    private static final int STATUS_NEW = 0;
    private static final int STATUS_FOLLOWING = 1;
    private static final int STATUS_BOOKED = 2;
    private static final int STATUS_VISITED = 3;
    private static final int STATUS_CONVERTED = 4;
    private static final int STATUS_CLOSED = 5;

    @Override
    public Page<LeadInfo> pageLeads(int pageNum, int pageSize, Integer status, Integer sourceChannel,
                                    Long courseId, String keyword, Boolean followUpDue) {
        if (status != null && (status < STATUS_NEW || status > STATUS_CLOSED)) {
            throw new BusinessException(400, "线索状态仅支持 0-5");
        }
        if (sourceChannel != null && (sourceChannel < 1 || sourceChannel > 4)) {
            throw new BusinessException(400, "来源渠道仅支持 1-4");
        }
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
        if (lead == null || !StringUtils.hasText(lead.getStudentName())) {
            throw new BusinessException(400, "学员姓名不能为空");
        }
        if (!StringUtils.hasText(lead.getParentPhone())) {
            throw new BusinessException(400, "联系电话不能为空");
        }
        if (lead.getSourceChannel() != null && (lead.getSourceChannel() < 1 || lead.getSourceChannel() > 4)) {
            throw new BusinessException(400, "来源渠道仅支持 1-4");
        }
        lead.setStudentName(lead.getStudentName().trim());
        lead.setParentPhone(lead.getParentPhone().trim());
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
        if (lead.getStudentName() != null && !StringUtils.hasText(lead.getStudentName())) {
            throw new BusinessException(400, "学员姓名不能为空");
        }
        if (lead.getParentPhone() != null && !StringUtils.hasText(lead.getParentPhone())) {
            throw new BusinessException(400, "联系电话不能为空");
        }
        if (lead.getSourceChannel() != null && (lead.getSourceChannel() < 1 || lead.getSourceChannel() > 4)) {
            throw new BusinessException(400, "来源渠道仅支持 1-4");
        }
        if (lead.getStudentName() != null) {
            lead.setStudentName(lead.getStudentName().trim());
        }
        if (lead.getParentPhone() != null) {
            lead.setParentPhone(lead.getParentPhone().trim());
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
        // V43：线索关闭时取消其名下在途试听预约（待确认/已确认），释放试听教室名额并防止继续签到/爽约
        cancelActiveTrialsForLead(id, "线索已关闭，试听预约自动取消");
        return leadInfoMapper.selectById(id);
    }

    /** V43：取消线索下仍在途的试听预约（0-待确认/1-已确认 → 4-已取消）。 */
    private void cancelActiveTrialsForLead(Long leadId, String reason) {
        if (leadId == null || trialBookingMapper == null) {
            return;
        }
        try {
            trialBookingMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<TrialBooking>()
                    .eq(TrialBooking::getLeadId, leadId)
                    .in(TrialBooking::getStatus, 0, 1)
                    .set(TrialBooking::getStatus, 4)
                    .set(TrialBooking::getFeedback, reason));
        } catch (Exception e) {
            log.warn("取消线索在途试听预约失败: leadId={}, {}", leadId, e.getMessage());
        }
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
        // INC-121：这里原先无条件用请求值覆盖 next_follow_up_at。
        // 前端「添加跟进」表单里下次跟进时间是选填项，销售只填内容不填时间时，
        // 计划好的下次跟进时间被抹成 NULL，线索直接从「待跟进」列表消失，且无任何提示。
        // 改为：填了就用新值；没填就保留原值（仍停在计划时间上，逾期会继续出现在列表里）。
        if (followUp.getNextFollowUpAt() != null) {
            leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                    .eq(LeadInfo::getId, leadId)
                    .set(LeadInfo::getNextFollowUpAt, followUp.getNextFollowUpAt()));
        }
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
        // V43：线索转正后取消仍在途的试听预约，避免继续占用试听名额/被签到爽约
        cancelActiveTrialsForLead(id, "线索已转正，试听预约自动取消");
        // 2. 创建正式学员（在读）
        // INC-25：先按「姓名 + 联系电话」复用已有学员档案，避免同一孩子被转正出多条学员记录
        // （重复档案会导致课时账户分裂、家长绑定错乱、到课率统计翻倍）。
        Student student = null;
        if (lead.getParentPhone() != null && !lead.getParentPhone().isBlank()
                && lead.getStudentName() != null && !lead.getStudentName().isBlank()) {
            student = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                            .eq(Student::getContactPhone, lead.getParentPhone())
                            .eq(Student::getName, lead.getStudentName())
                            .orderByAsc(Student::getId))
                    .stream().findFirst().orElse(null);
        }
        if (student != null) {
            // 已存在（可能已退班）→ 恢复在读，不再新建
            if (!Integer.valueOf(1).equals(student.getStatus())) {
                student.setStatus(1);
                studentMapper.updateById(student);
            }
        } else {
            student = new Student();
            student.setName(lead.getStudentName());
            student.setContactPhone(lead.getParentPhone());
            student.setStatus(1);
            try {
                studentMapper.insert(student);
            } catch (DuplicateKeyException e) {
                throw new BusinessException(409, "学员创建冲突，请重试");
            }
        }

        // 2.1 解析家长：优先试听预约记录的 parent_user_id，其次手机号匹配 PARENT，
        //     都没有则创建家长账号（随机初始密码仅本次响应返回一次）。
        ParentResolution parentResolution = resolveParentUserId(lead, student, request.getParentUserId());
        Long parentUserId = parentResolution.userId();
        bindParentStudent(parentUserId, student.getId());

        // 3. 可选：复用正式报名创建逻辑（重复报名、班级容量、时间冲突、课程班级校验）
        Long enrollmentId = null;
        Enrollment createdEnrollment = null;
        if (Boolean.TRUE.equals(request.getCreateEnrollment())) {
            Enrollment enrollment = new Enrollment();
            enrollment.setStudentId(student.getId());
            enrollment.setParentUserId(parentUserId);
            enrollment.setCourseId(lead.getInterestedCourseId());
            enrollment.setClassId(request.getClassId());
            enrollment.setStatus(1); // 待审核
            createdEnrollment = enrollmentService.create(enrollment);
            enrollmentId = createdEnrollment.getId();
        }
        // 4. 回填转化结果（status 已在 CAS 中置 4）
        leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                .eq(LeadInfo::getId, id)
                .set(LeadInfo::getConvertedStudentId, student.getId())
                .set(LeadInfo::getConvertedEnrollmentId, enrollmentId));

        // 5. 复用现有家长通知通道：报名创建成功即通知家长
        if (createdEnrollment != null) {
            Enrollment created = createdEnrollment;
            com.pzhu.eduadmin.common.AfterCommitNotifier.run(
                    () -> parentNotifyService.notifyEnrollmentCreated(created));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("leadId", id);
        result.put("studentId", student.getId());
        result.put("enrollmentId", enrollmentId);
        result.put("parentUserId", parentUserId);
        if (parentResolution.initialPassword() != null) {
            result.put("parentInitialPassword", parentResolution.initialPassword());
        }
        try {
            operationLogService.log("潜客管理", "线索转正（学员=" + student.getName()
                    + "，线索id=" + id + "）", "LEAD", id);
        } catch (Exception e) {
            log.warn("线索转正操作日志写入失败: {}", e.getMessage());
        }
        return result;
    }

    /** 家长解析结果：initialPassword 仅新建账号时非空，用于响应一次性返回。 */
    private record ParentResolution(Long userId, String initialPassword) {}

    private static final java.security.SecureRandom PASSWORD_RANDOM = new java.security.SecureRandom();

    /** 生成 10 位随机初始密码（同时含字母与数字，满足 PasswordPolicy）。 */
    private static String generateInitialPassword() {
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz";
        String digits = "23456789";
        String all = letters + digits;
        java.util.List<Character> chars = new java.util.ArrayList<>(10);
        chars.add(letters.charAt(PASSWORD_RANDOM.nextInt(letters.length())));
        chars.add(digits.charAt(PASSWORD_RANDOM.nextInt(digits.length())));
        for (int i = 0; i < 8; i++) {
            chars.add(all.charAt(PASSWORD_RANDOM.nextInt(all.length())));
        }
        java.util.Collections.shuffle(chars, PASSWORD_RANDOM);
        StringBuilder sb = new StringBuilder(10);
        for (Character c : chars) {
            sb.append(c);
        }
        return sb.toString();
    }

    /** 解析/创建线索对应家长账号。 */
    private ParentResolution resolveParentUserId(LeadInfo lead, Student student, Long preferredParentUserId) {
        if (preferredParentUserId != null) {
            User specified = userMapper.selectById(preferredParentUserId);
            if (specified == null || !"PARENT".equals(specified.getRoleCode())) {
                throw new BusinessException(400, "指定的家长账号不存在或不是家长角色");
            }
            return new ParentResolution(specified.getId(), null);
        }
        // 试听预约转化：直接复用家长 H5 提交时记录的账号
        TrialBooking trial = trialBookingMapper.selectOne(
                new LambdaQueryWrapper<TrialBooking>()
                        .eq(TrialBooking::getLeadId, lead.getId())
                        .isNotNull(TrialBooking::getParentUserId)
                        .orderByDesc(TrialBooking::getId)
                        .last("LIMIT 1"));
        if (trial != null && trial.getParentUserId() != null) {
            return new ParentResolution(trial.getParentUserId(), null);
        }
        // 手机号匹配已有家长：多个账号时禁止 LIMIT 1 自动挑人，交给操作人显式指定
        if (StringUtils.hasText(lead.getParentPhone())) {
            List<User> parents = userMapper.selectList(
                    new LambdaQueryWrapper<User>()
                            .eq(User::getPhone, lead.getParentPhone())
                            .eq(User::getRoleCode, "PARENT")
                            .orderByAsc(User::getId));
            if (parents.size() > 1) {
                String candidates = parents.stream()
                        .map(u -> u.getId() + "(" + u.getUsername() + ")")
                        .collect(java.util.stream.Collectors.joining("、"));
                throw new BusinessException(409,
                        "该手机号匹配到多个家长账号：" + candidates + "，请在转正请求中指定 parentUserId");
            }
            if (parents.size() == 1) {
                return new ParentResolution(parents.get(0).getId(), null);
            }
        }
        // 无匹配家长：创建家长账号（随机初始密码，首次登录强制改密）
        CreateUserRequest req = new CreateUserRequest();
        String phone = lead.getParentPhone();
        String username = StringUtils.hasText(phone) ? phone : "parent_lead_" + lead.getId();
        Long conflict = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, username));
        if (conflict != null && conflict > 0) {
            username = username + "_" + lead.getId();
        }
        req.setUsername(username);
        // 必须满足 PasswordPolicy（同时含字母和数字），且首次登录强制改密；使用 SecureRandom 防可预测
        String initialPassword = generateInitialPassword();
        req.setPassword(initialPassword);
        req.setMustChangePassword(1);
        req.setRealName(StringUtils.hasText(lead.getParentName())
                ? lead.getParentName()
                : (student.getName() != null ? student.getName() + "家长" : "家长"));
        if (StringUtils.hasText(phone) && phone.matches("^1[3-9]\\d{9}$")) {
            req.setPhone(phone);
        }
        req.setRoleCode("PARENT");
        User parent = userService.createUser(req);
        return new ParentResolution(parent.getId(), initialPassword);
    }

    /** 建立家长-学员绑定；唯一键冲突时静默忽略（已绑定）。 */
    private void bindParentStudent(Long parentUserId, Long studentId) {
        if (parentUserId == null || studentId == null) return;
        Long exists = parentStudentMapper.selectCount(
                new LambdaQueryWrapper<ParentStudent>()
                        .eq(ParentStudent::getParentUserId, parentUserId)
                        .eq(ParentStudent::getStudentId, studentId));
        if (exists != null && exists > 0) return;
        ParentStudent ps = new ParentStudent();
        ps.setParentUserId(parentUserId);
        ps.setStudentId(studentId);
        ps.setRelation("家长");
        try {
            parentStudentMapper.insert(ps);
        } catch (DuplicateKeyException ignored) {
            // 并发绑定已在其它事务完成
        }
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
