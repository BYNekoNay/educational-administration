package com.pzhu.eduadmin.modules.lead.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.course.entity.ClassGroup;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.lead.dto.ParentTrialRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 试听预约服务（V19）。
 *
 * <p>状态机：0 待确认 →(确认)→ 1 已确认 →(签到)→ 2 已到店试听 / →(爽约)→ 3 爽约；
 * 0/1 可取消 → 4。确认/到店联动推进关联潜客线索（→ 2 已约试听 / → 3 已试听）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrialServiceImpl implements TrialService {

    private final TrialBookingMapper trialBookingMapper;
    private final LeadInfoMapper leadInfoMapper;
    private final UserMapper userMapper;
    private final ParentNotifyService parentNotifyService;
    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassGroupMapper classGroupMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ClassroomMapper classroomMapper;
    private final EntityNameResolver nameResolver;
    private final OperationLogService operationLogService;

    private static final int STATUS_PENDING = 0;
    private static final int STATUS_CONFIRMED = 1;
    private static final int STATUS_VISITED = 2;
    private static final int STATUS_NO_SHOW = 3;
    private static final int STATUS_CANCELLED = 4;

    @Override
    public Page<TrialBooking> pageTrials(int pageNum, int pageSize, Integer status, Long courseId, String keyword) {
        LambdaQueryWrapper<TrialBooking> wrapper = new LambdaQueryWrapper<>();
        if (status != null) {
            wrapper.eq(TrialBooking::getStatus, status);
        }
        if (courseId != null) {
            wrapper.eq(TrialBooking::getCourseId, courseId);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(TrialBooking::getStudentName, keyword)
                    .or().like(TrialBooking::getParentName, keyword)
                    .or().like(TrialBooking::getParentPhone, keyword));
        }
        wrapper.orderByDesc(TrialBooking::getId);
        return trialBookingMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking createTrial(TrialBooking booking, Long operatorId) {
        booking.setId(null);
        booking.setStatus(STATUS_PENDING);
        booking.setCheckedInAt(null);
        booking.setOperatorId(operatorId);
        if (!StringUtils.hasText(booking.getParentPhone())) {
            throw new BusinessException(400, "联系电话不能为空");
        }
        trialBookingMapper.insert(booking);
        return booking;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking confirmTrial(Long id, Long scheduleId, Long operatorId) {
        TrialBooking booking = requireTrial(id);
        if (booking.getStatus() == null || booking.getStatus() != STATUS_PENDING) {
            throw new BusinessException(409, "仅待确认的预约可确认试听");
        }
        if (scheduleId == null) {
            throw new BusinessException(400, "请选择试听课次");
        }
        ScheduleLesson lesson = scheduleLessonMapper.selectById(scheduleId);
        if (lesson == null) {
            throw new BusinessException(404, "试听课次不存在");
        }
        if (lesson.getStatus() == null || lesson.getStatus() != 1) {
            throw new BusinessException(409, "试听课次不是待上课状态");
        }
        if (lesson.getLessonDate() == null || lesson.getLessonDate().isBefore(LocalDate.now())) {
            throw new BusinessException(409, "试听课次已过期，请选择未来课次");
        }
        if (lesson.getStartTime() != null
                && LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime()).isBefore(LocalDateTime.now())) {
            throw new BusinessException(409, "试听课次已开始，无法确认");
        }
        ClassGroup trialClass = lesson.getClassId() != null ? classGroupMapper.selectById(lesson.getClassId()) : null;
        if (trialClass == null || (booking.getCourseId() != null && !booking.getCourseId().equals(trialClass.getCourseId()))) {
            throw new BusinessException(409, "试听课次与预约课程不一致");
        }
        // 试听不占正式在班名额，但教室座位是共享的（INC-32）：
        // 原实现只数同课次的已确认试听人数，忽略了该班正式在班学员，班级 8 人满员时仍能塞 8 个试听。
        Long activeCount = trialBookingMapper.selectCount(new LambdaQueryWrapper<TrialBooking>()
                .eq(TrialBooking::getScheduleId, scheduleId)
                .eq(TrialBooking::getStatus, STATUS_CONFIRMED));
        Long enrolledCount = classStudentMapper.selectCount(new LambdaQueryWrapper<ClassStudent>()
                .eq(ClassStudent::getClassId, lesson.getClassId())
                .eq(ClassStudent::getStatus, 1));
        long used = (activeCount == null ? 0 : activeCount) + (enrolledCount == null ? 0 : enrolledCount);
        int max = trialClass.getMaxStudentCount() != null ? trialClass.getMaxStudentCount() : 0;
        if (max > 0 && used >= max) {
            throw new BusinessException(409, "该课次班级已满（在班 " + enrolledCount + " 人 + 试听 "
                    + activeCount + " 人，容量 " + max + "），请换课次");
        }
        // CAS 0→1 + 绑定课次
        int updated = trialBookingMapper.update(null, new LambdaUpdateWrapper<TrialBooking>()
                .eq(TrialBooking::getId, id)
                .eq(TrialBooking::getStatus, STATUS_PENDING)
                .set(TrialBooking::getStatus, STATUS_CONFIRMED)
                .set(TrialBooking::getScheduleId, scheduleId)
                .set(TrialBooking::getOperatorId, operatorId));
        if (updated == 0) {
            throw new BusinessException(409, "预约状态已变更，请刷新后重试");
        }
        // 推进关联线索 → 2 已约试听（仅未约未转化未关闭状态）
        advanceLead(booking.getLeadId(), 2);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setScheduleId(scheduleId);
        com.pzhu.eduadmin.common.AfterCommitNotifier.run(
                () -> parentNotifyService.notifyTrialToUser(booking.getParentUserId(), booking, "CONFIRMED"));
        try {
            operationLogService.log("试听管理", "确认试听预约（学员=" + booking.getStudentName()
                    + "，预约id=" + id + "）", "TRIAL_BOOKING", id);
        } catch (Exception e) {
            log.warn("试听确认操作日志写入失败: {}", e.getMessage());
        }
        return booking;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking checkInTrial(Long id, String feedback, Long operatorId) {
        TrialBooking booking = requireTrial(id);
        if (booking.getStatus() == null || booking.getStatus() != STATUS_CONFIRMED) {
            throw new BusinessException(409, "仅已确认的预约可签到试听");
        }
        // INC-32：签到要有时间窗，否则可以提前几天把"已到店"点掉，试听到店率失真
        LocalDateTime start = trialLessonStart(booking);
        if (start != null && LocalDateTime.now().isBefore(start.minusMinutes(30))) {
            throw new BusinessException(409, "试听课次 " + start.toLocalDate() + " " + start.toLocalTime()
                    + " 才开始，开课前 30 分钟内才能签到");
        }
        int updated = trialBookingMapper.update(null, new LambdaUpdateWrapper<TrialBooking>()
                .eq(TrialBooking::getId, id)
                .eq(TrialBooking::getStatus, STATUS_CONFIRMED)
                .set(TrialBooking::getStatus, STATUS_VISITED)
                .set(TrialBooking::getCheckedInAt, LocalDateTime.now())
                .set(TrialBooking::getFeedback, StringUtils.hasText(feedback) ? feedback : null)
                .set(TrialBooking::getOperatorId, operatorId));
        if (updated == 0) {
            throw new BusinessException(409, "预约状态已变更，请刷新后重试");
        }
        advanceLead(booking.getLeadId(), 3);
        booking.setStatus(STATUS_VISITED);
        booking.setCheckedInAt(LocalDateTime.now());
        booking.setFeedback(feedback);
        try {
            operationLogService.log("试听管理", "试听到店签到（学员=" + booking.getStudentName()
                    + "，预约id=" + id + "）", "TRIAL_BOOKING", id);
        } catch (Exception e) {
            log.warn("试听签到操作日志写入失败: {}", e.getMessage());
        }
        return booking;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking noShowTrial(Long id, Long operatorId) {
        TrialBooking booking = requireTrial(id);
        if (booking.getStatus() == null || booking.getStatus() != STATUS_CONFIRMED) {
            throw new BusinessException(409, "仅已确认的预约可标记爽约");
        }
        // INC-32：爽约只能在课次开始之后判定，课前无法知道家长到底来不来
        LocalDateTime start = trialLessonStart(booking);
        if (start != null && LocalDateTime.now().isBefore(start)) {
            throw new BusinessException(409, "试听课次尚未开始（" + start.toLocalDate() + " " + start.toLocalTime()
                    + "），不能标记爽约");
        }
        int updated = trialBookingMapper.update(null, new LambdaUpdateWrapper<TrialBooking>()
                .eq(TrialBooking::getId, id)
                .eq(TrialBooking::getStatus, STATUS_CONFIRMED)
                .set(TrialBooking::getStatus, STATUS_NO_SHOW)
                .set(TrialBooking::getOperatorId, operatorId));
        if (updated == 0) {
            throw new BusinessException(409, "预约状态已变更，请刷新后重试");
        }
        booking.setStatus(STATUS_NO_SHOW);
        return booking;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking cancelTrial(Long id, Long operatorId) {
        TrialBooking booking = requireTrial(id);
        if (booking.getStatus() == null
                || (booking.getStatus() != STATUS_PENDING && booking.getStatus() != STATUS_CONFIRMED)) {
            throw new BusinessException(409, "仅待确认或已确认的预约可取消");
        }
        int updated = trialBookingMapper.update(null, new LambdaUpdateWrapper<TrialBooking>()
                .eq(TrialBooking::getId, id)
                .in(TrialBooking::getStatus, List.of(STATUS_PENDING, STATUS_CONFIRMED))
                .set(TrialBooking::getStatus, STATUS_CANCELLED)
                .set(TrialBooking::getOperatorId, operatorId));
        if (updated == 0) {
            throw new BusinessException(409, "预约状态已变更，请刷新后重试");
        }
        booking.setStatus(STATUS_CANCELLED);
        com.pzhu.eduadmin.common.AfterCommitNotifier.run(
                () -> parentNotifyService.notifyTrialToUser(booking.getParentUserId(), booking, "CANCELLED"));
        return booking;
    }

    // ==================== 家长 H5 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking parentCreateTrial(Long parentUserId, ParentTrialRequest request) {
        User parent = userMapper.selectById(parentUserId);
        if (parent == null) {
            throw new BusinessException(404, "家长账号不存在");
        }
        String phone = StringUtils.hasText(request.getParentPhone())
                ? request.getParentPhone() : parent.getPhone();
        if (!StringUtils.hasText(phone)) {
            throw new BusinessException(400, "联系电话不能为空，请先完善个人信息或填写联系电话");
        }
        String parentName = StringUtils.hasText(request.getParentName())
                ? request.getParentName() : parent.getRealName();
        // 自动创建/关联线索（INC-26）：
        // 同一手机号可能对应多个孩子（兄弟姐妹），只按手机号取「任意最新线索」会把二宝的试听
        // 挂到大宝的线索上，甚至复用到已转化/已关闭线索。改为「手机号 + 学员姓名」且仅限
        // 仍在跟进的线索（0新/1跟进中/2已预约/3已到访）。
        LeadInfo lead = leadInfoMapper.selectList(new LambdaQueryWrapper<LeadInfo>()
                        .eq(LeadInfo::getParentPhone, phone)
                        .eq(LeadInfo::getStudentName, request.getStudentName())
                        .in(LeadInfo::getStatus, java.util.List.of(0, 1, 2, 3))
                        .orderByDesc(LeadInfo::getId))
                .stream().findFirst().orElse(null);
        if (lead == null) {
            lead = new LeadInfo();
            lead.setStudentName(request.getStudentName());
            lead.setParentName(parentName);
            lead.setParentPhone(phone);
            lead.setInterestedCourseId(request.getCourseId());
            lead.setSourceChannel(1); // 线上H5
            lead.setStatus(0); // 新线索
            leadInfoMapper.insert(lead);
        }
        TrialBooking booking = new TrialBooking();
        booking.setLeadId(lead.getId());
        booking.setParentUserId(parentUserId);
        booking.setStudentName(request.getStudentName());
        booking.setParentName(parentName);
        booking.setParentPhone(phone);
        booking.setCourseId(request.getCourseId());
        booking.setPreferredDate(request.getPreferredDate());
        booking.setStatus(STATUS_PENDING);
        if (StringUtils.hasText(request.getRemark())) {
            // 备注无独立列，并入 lead.remark 便于顾问跟进。
            // INC-26：追加而不是覆盖——原实现会把顾问已写的跟进笔记整段冲掉。
            String merged = StringUtils.hasText(lead.getRemark())
                    ? lead.getRemark() + "；" + request.getRemark() : request.getRemark();
            leadInfoMapper.update(null, new LambdaUpdateWrapper<LeadInfo>()
                    .eq(LeadInfo::getId, lead.getId())
                    .set(LeadInfo::getRemark, merged));
        }
        trialBookingMapper.insert(booking);
        return booking;
    }

    @Override
    public List<Map<String, Object>> getParentTrials(Long parentUserId) {
        List<TrialBooking> bookings = trialBookingMapper.selectList(new LambdaQueryWrapper<TrialBooking>()
                .eq(TrialBooking::getParentUserId, parentUserId)
                .orderByDesc(TrialBooking::getId));
        // 批量聚合课程名与确认后课次信息
        Set<Long> courseIds = bookings.stream().map(TrialBooking::getCourseId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> scheduleIds = bookings.stream().map(TrialBooking::getScheduleId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ScheduleLesson> lessons = scheduleIds.isEmpty() ? Map.of()
                : scheduleLessonMapper.selectBatchIds(scheduleIds).stream()
                        .collect(Collectors.toMap(ScheduleLesson::getId, l -> l, (a, b) -> a));
        Map<Long, ClassGroup> classes = lessons.values().stream()
                .map(ScheduleLesson::getClassId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet()).isEmpty() ? Map.of()
                : classGroupMapper.selectBatchIds(lessons.values().stream()
                        .map(ScheduleLesson::getClassId).filter(java.util.Objects::nonNull)
                        .collect(Collectors.toSet())).stream()
                        .collect(Collectors.toMap(ClassGroup::getId, g -> g, (a, b) -> a));
        Map<Long, Classroom> rooms = lessons.values().stream()
                .map(ScheduleLesson::getClassroomId).filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet()).isEmpty() ? Map.of()
                : classroomMapper.selectBatchIds(lessons.values().stream()
                        .map(ScheduleLesson::getClassroomId).filter(java.util.Objects::nonNull)
                        .collect(Collectors.toSet())).stream()
                        .collect(Collectors.toMap(Classroom::getId, r -> r, (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>(bookings.size());
        for (TrialBooking b : bookings) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", b.getId());
            row.put("studentName", b.getStudentName());
            row.put("courseName", b.getCourseId() != null ? nameResolver.getCourseName(b.getCourseId()) : null);
            row.put("preferredDate", b.getPreferredDate());
            row.put("status", b.getStatus());
            row.put("feedback", b.getFeedback());
            row.put("createdAt", b.getCreatedAt());
            row.put("checkedInAt", b.getCheckedInAt());
            ScheduleLesson lesson = lessons.get(b.getScheduleId());
            if (lesson != null) {
                row.put("lessonDate", lesson.getLessonDate());
                row.put("startTime", lesson.getStartTime());
                row.put("endTime", lesson.getEndTime());
                ClassGroup group = classes.get(lesson.getClassId());
                row.put("className", group != null ? group.getClassName() : null);
                Classroom room = rooms.get(lesson.getClassroomId());
                row.put("classroomName", room != null ? room.getName() : null);
            }
            result.add(row);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TrialBooking parentCancelTrial(Long parentUserId, Long id) {
        TrialBooking booking = requireTrial(id);
        // 归属强校验：只能取消自己提交的预约
        if (booking.getParentUserId() == null || !booking.getParentUserId().equals(parentUserId)) {
            throw new BusinessException(403, "无权操作该预约");
        }
        if (booking.getStatus() == null
                || (booking.getStatus() != STATUS_PENDING && booking.getStatus() != STATUS_CONFIRMED)) {
            throw new BusinessException(409, "仅待确认或已确认的预约可取消");
        }
        int updated = trialBookingMapper.update(null, new LambdaUpdateWrapper<TrialBooking>()
                .eq(TrialBooking::getId, id)
                .eq(TrialBooking::getParentUserId, parentUserId)
                .in(TrialBooking::getStatus, List.of(STATUS_PENDING, STATUS_CONFIRMED))
                .set(TrialBooking::getStatus, STATUS_CANCELLED));
        if (updated == 0) {
            throw new BusinessException(409, "预约状态已变更，请刷新后重试");
        }
        booking.setStatus(STATUS_CANCELLED);
        com.pzhu.eduadmin.common.AfterCommitNotifier.run(
                () -> parentNotifyService.notifyTrialToUser(parentUserId, booking, "CANCELLED"));
        return booking;
    }

    // ==================== 内部工具 ====================

    private TrialBooking requireTrial(Long id) {
        TrialBooking booking = trialBookingMapper.selectById(id);
        if (booking == null) {
            throw new BusinessException(404, "试听预约不存在");
        }
        return booking;
    }

    /** 试听课次开始时间；未绑课次或课次缺时间时返回 null（历史数据不阻断操作）。 */
    private LocalDateTime trialLessonStart(TrialBooking booking) {
        if (booking.getScheduleId() == null) {
            return null;
        }
        ScheduleLesson lesson = scheduleLessonMapper.selectById(booking.getScheduleId());
        if (lesson == null || lesson.getLessonDate() == null || lesson.getStartTime() == null) {
            return null;
        }
        return LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime());
    }

    /** 推进关联线索至目标状态（仅低阶段可推进：新线索/跟进中→已约试听；已约→已试听）。 */
    private void advanceLead(Long leadId, int targetStatus) {
        if (leadId == null) {
            return;
        }
        try {
            LambdaUpdateWrapper<LeadInfo> wrapper = new LambdaUpdateWrapper<LeadInfo>()
                    .eq(LeadInfo::getId, leadId);
            if (targetStatus == 2) {
                wrapper.in(LeadInfo::getStatus, List.of(0, 1));
            } else if (targetStatus == 3) {
                wrapper.eq(LeadInfo::getStatus, 2);
            } else {
                return;
            }
            wrapper.set(LeadInfo::getStatus, targetStatus);
            leadInfoMapper.update(null, wrapper);
        } catch (Exception e) {
            // 线索推进失败不阻塞试听主流程
            log.warn("试听联动推进线索失败, leadId={}, target={}", leadId, targetStatus, e);
        }
    }
}
