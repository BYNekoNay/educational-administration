package com.pzhu.eduadmin.modules.schedule.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.CacheNames;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.mapper.AttendanceMapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.notification.service.ReminderService;
import com.pzhu.eduadmin.modules.salary.entity.TeacherSalary;
import com.pzhu.eduadmin.modules.salary.mapper.TeacherSalaryMapper;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.LoginUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 课次结课闭环（P0）。
 *
 * <p>结课口径：schedule_lesson.status 1-待上课 → 2-已完成。
 * 三条入口：</p>
 * <ol>
 *   <li>定时任务：课次结束时间已过且仍为待上课，自动置已完成；</li>
 *   <li>教师/教务确认结课接口；</li>
 *   <li>考勤全部提交后由 AttendanceServiceImpl 自动结课。</li>
 * </ol>
 *
 * <p>课程薪资/工作量/进度/看板只统计「已完成 + 有有效考勤」，因此自动结课不会虚增薪资。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LessonCompletionService {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final OperationLogService operationLogService;
    private final ClassStudentMapper classStudentMapper;
    private final AttendanceMapper attendanceMapper;
    private final StudentMapper studentMapper;
    private final TeacherSalaryMapper teacherSalaryMapper;

    /** 提醒服务为可选依赖，便于单测；生产由 Spring 注入。 */
    @Autowired(required = false)
    private ReminderService reminderService;

    /** INC-84：结课时顺带失效挂在课次上的待审申请，可选依赖，便于单测。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.schedule.mapper.ScheduleAdjustRequestMapper scheduleAdjustRequestMapper;
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.attendance.mapper.LeaveRequestMapper leaveRequestMapper;
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.notification.service.NotificationService notificationService;

    /** INC-150：结课/取消课次时顺带收尾挂在该课次上的待补课记录，可选依赖便于单测。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.student.mapper.MakeupLessonMapper makeupLessonMapper;

    /** V43：已确认试听预约随课次迁移/失效（可选依赖，单测为 null 时跳过）。 */
    @Autowired(required = false)
    private com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialBookingMapper;

    /** 可选缓存管理器：定时结课仅在有课次实际结课时清缓存，空跑不击穿 60s TTL 缓存。 */
    @Autowired(required = false)
    private CacheManager cacheManager;

    private void evictDashboardCachesIfNeeded(int updated) {
        if (updated <= 0 || cacheManager == null) {
            return;
        }
        for (String name : new String[]{CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }

    /** 每 5 分钟扫描一次已结束仍待上课的课次，自动结课。 */
    @Scheduled(cron = "0 */5 * * * ?", zone = "Asia/Shanghai")
    public void autoCompletePastLessons() {
        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();
        try {
            // 逐条 CAS 结课，便于在状态变更后评估考勤是否待补录（批量 update 拿不到课次明细）
            List<ScheduleLesson> candidates = scheduleLessonMapper.selectList(
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .eq(ScheduleLesson::getStatus, 1)
                            .and(w -> w
                                    .lt(ScheduleLesson::getLessonDate, today)
                                    .or(o -> o.eq(ScheduleLesson::getLessonDate, today)
                                            .le(ScheduleLesson::getEndTime, now))));
            int updated = 0;
            for (ScheduleLesson lesson : candidates) {
                int rows = scheduleLessonMapper.update(null,
                        new LambdaUpdateWrapper<ScheduleLesson>()
                                .eq(ScheduleLesson::getId, lesson.getId())
                                .eq(ScheduleLesson::getStatus, 1)
                                .set(ScheduleLesson::getStatus, 2)
                                .set(ScheduleLesson::getCompleteTime, LocalDateTime.now()));
                if (rows > 0) {
                    updated++;
                    lesson.setStatus(2);
                    try {
                        evaluateAttendancePending(lesson);
                    } catch (Exception e) {
                        log.warn("结课考勤待补录评估失败, lessonId={}", lesson.getId(), e);
                    }
                    // INC-84：结课后该课次上的待审申请已无意义，统一失效并通知发起人
                    try {
                        invalidatePendingRequests(lesson);
                    } catch (Exception e) {
                        log.warn("结课失效待审申请失败, lessonId={}", lesson.getId(), e);
                    }
                }
            }
            if (updated > 0) {
                log.info("定时结课：{} 条已过结束时间的待上课课次自动置为已完成", updated);
                evictDashboardCachesIfNeeded(updated);
            }
        } catch (Exception e) {
            log.error("定时结课任务执行异常", e);
        }
    }

    /**
     * INC-84：课次结束时失效其上的待审调课单与待审请假单。
     *
     * <p>调课审批与「请假安排代课」都要求原课次仍为待上课（status=1），而本服务的定时结课每 5 分钟
     * 就会把过期课次置为已完成。课次一结束，仍未审批的申请永远停在「待审批」：教务点通过必然 409，
     * 列表里一直挂着，既没有超时撤销也没有提醒，成为死单。这里在结课动作上顺带收尾，
     * 并通知发起人，避免教师以为自己的请假/调课还有效而实际未按排课代课。</p>
     *
     * <p>只处理 status=1 的申请，已审结的历史单据不动。</p>
     */
    /** INC-84：定时结课入口，沿用「课次已结束」文案。 */
    private void invalidatePendingRequests(ScheduleLesson lesson) {
        invalidatePendingRequests(lesson, "课次已结束");
    }

    /**
     * INC-150：对外公开，供「停用班级批量取消课次」「快速调课改时间」等
     * 同样会让在途申请失去意义的入口复用同一套收尾逻辑。
     *
     * <p>此前收尾只挂在定时结课上：班级被停用（课次批量置 3-已取消）或教务直接拖拽改时间后，
     * 挂在这些课次上的待审调课单永远停在「待审批」——审批时因课次状态非 1 被 409，
     * 变成既不失败也不成功的死单，教师/家长以为申请还在走。</p>
     *
     * @param cause 失效原因文案前缀（如「课次已结束」「课次已取消」）
     */
    public void invalidatePendingRequests(ScheduleLesson lesson, String cause) {
        if (lesson == null || lesson.getId() == null) {
            return;
        }
        String reasonText = (cause == null || cause.isBlank()) ? "课次已失效" : cause.trim();
        invalidatePendingAdjustRequests(lesson, reasonText);
        if (leaveRequestMapper != null) {
            List<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest> pendingLeaves =
                    leaveRequestMapper.selectList(
                            new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<
                                    com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                                    .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getScheduleId,
                                            lesson.getId())
                                    .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 1));
            if (!pendingLeaves.isEmpty()) {
                leaveRequestMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                                .in(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getId,
                                        pendingLeaves.stream()
                                                .map(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getId)
                                                .toList())
                                .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 1)
                                .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 5)
                                .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getAuditRemark,
                                        reasonText + "，请假申请自动失效"));
                if (notificationService != null) {
                    for (com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest lr : pendingLeaves) {
                        // 家长未绑定时不能用 studentId 冒充 userId，避免把通知错发给同 ID 的其他用户
                        if (lr.getParentUserId() == null) {
                            continue;
                        }
                        notifyRequestInvalid(lr.getParentUserId(),
                                "请假申请已失效",
                                "你在 " + lr.getLessonDate() + " 提交的请假申请已因" + reasonText + "而自动失效，"
                                        + "如仍需请假请联系教务补录考勤。",
                                "LEAVE_INVALID:" + lr.getId() + ":");
                    }
                }
            }
        }
        // INC-150：挂在该课次上的待补课记录在课次失效时取消；但正常结课（status=2）后
        // 目标课次仍是补课完成的合法落点（MakeupServiceImpl 允许 status=1/2），不能连带取消。
        if (makeupLessonMapper != null && !Integer.valueOf(2).equals(lesson.getStatus())) {
            try {
                int cancelled = makeupLessonMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                                // 只取消“补课目标课次”被取消/结束的补课单；
                                // 原课次正常结课是补课的前提，不能连带取消学员已约好的补课。
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getTargetScheduleId,
                                        lesson.getId())
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 0)
                                .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 2)
                                .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getRemark,
                                        reasonText + "，补课安排自动取消"));
                if (cancelled > 0) {
                    log.info("课次 {} {}：{} 条待补课记录已随课次取消", lesson.getId(), reasonText, cancelled);
                }
            } catch (Exception e) {
                log.warn("收尾待补课记录失败: lessonId={}", lesson.getId(), e);
            }
        }
    }

    /**
     * V43：课次被取消/删除/调整时，除待审申请外还需失效已确认试听预约，
     * 避免试听预约继续挂在已取消的课次上被签到或占用名额。
     */
    public void cancelTrialBookingsForLesson(ScheduleLesson lesson, String cause) {
        if (lesson == null || lesson.getId() == null || trialBookingMapper == null) {
            return;
        }
        try {
            int cancelled = trialBookingMapper.update(null,
                    new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>()
                            .eq(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getScheduleId, lesson.getId())
                            .eq(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus, 1)
                            .set(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus, 4)
                            .set(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getFeedback,
                                    (cause == null || cause.isBlank() ? "课次已失效" : cause) + "，试听预约自动取消"));
            if (cancelled > 0) {
                log.info("课次 {} 关联的 {} 条已确认试听已自动取消", lesson.getId(), cancelled);
            }
        } catch (Exception e) {
            log.warn("取消课次关联试听预约失败: lessonId={}", lesson.getId(), e);
        }
    }

    /**
     * V43：调课/代课生成替换课次后，把原课次上的待审/已批准请假单、待补课安排与已确认试听
     * 迁移到新课次，避免变成孤儿死单；已批准请假同步在新课次补建请假考勤（原课次考勤已作废）。
     */
    public void migrateLessonReferences(ScheduleLesson oldLesson, ScheduleLesson newLesson) {
        if (oldLesson == null || newLesson == null || oldLesson.getId() == null || newLesson.getId() == null
                || oldLesson.getId().equals(newLesson.getId())) {
            return;
        }
        if (leaveRequestMapper != null) {
            try {
                List<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest> leaves = leaveRequestMapper.selectList(
                        new LambdaQueryWrapper<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                                .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getScheduleId,
                                        oldLesson.getId())
                                .in(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getStatus, 1, 2));
                for (com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest lr : leaves) {
                    leaveRequestMapper.update(null,
                            new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest>()
                                    .eq(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getId, lr.getId())
                                    .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getScheduleId,
                                            newLesson.getId())
                                    .set(com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest::getLessonDate,
                                            newLesson.getLessonDate()));
                    if (Integer.valueOf(2).equals(lr.getStatus()) && attendanceMapper != null) {
                        Long exists = attendanceMapper.selectCount(
                                new LambdaQueryWrapper<Attendance>()
                                        .eq(Attendance::getLessonId, newLesson.getId())
                                        .eq(Attendance::getStudentId, lr.getStudentId()));
                        if (exists == null || exists == 0) {
                            Attendance attendance = new Attendance();
                            attendance.setStudentId(lr.getStudentId());
                            attendance.setLessonId(newLesson.getId());
                            attendance.setStatus(3);
                            attendance.setDeductLessons(java.math.BigDecimal.ZERO);
                            attendance.setCheckTime(LocalDateTime.now());
                            attendance.setRemark("请假审批自动创建（调课/代课迁移）");
                            attendanceMapper.insert(attendance);
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("迁移请假单失败: old={}, new={}", oldLesson.getId(), newLesson.getId(), e);
            }
        }
        if (makeupLessonMapper != null) {
            try {
                makeupLessonMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getOriginalScheduleId,
                                        oldLesson.getId())
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 0)
                                .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getOriginalScheduleId,
                                        newLesson.getId()));
                makeupLessonMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.student.entity.MakeupLesson>()
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getTargetScheduleId,
                                        oldLesson.getId())
                                .eq(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getStatus, 0)
                                .set(com.pzhu.eduadmin.modules.student.entity.MakeupLesson::getTargetScheduleId,
                                        newLesson.getId()));
            } catch (Exception e) {
                log.warn("迁移补课安排失败: old={}, new={}", oldLesson.getId(), newLesson.getId(), e);
            }
        }
        if (trialBookingMapper != null) {
            try {
                trialBookingMapper.update(null,
                        new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.lead.entity.TrialBooking>()
                                .eq(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getScheduleId, oldLesson.getId())
                                .eq(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getStatus, 1)
                                .set(com.pzhu.eduadmin.modules.lead.entity.TrialBooking::getScheduleId,
                                        newLesson.getId()));
            } catch (Exception e) {
                log.warn("迁移试听预约失败: old={}, new={}", oldLesson.getId(), newLesson.getId(), e);
            }
        }
    }

    /**
     * INC-163：只失效该课次上的<b>待审调课申请</b>（不动请假、不动补课）。
     *
     * <p>快速调课（教务拖拽）直接把课次时间搬走但 status 仍为 1，课次本身还活着：
     * 请假申请针对的仍是这节课，不该被撤销；而教师此前提交的调课申请里的期望时间
     * 是按<b>旧时间</b>算的，教务已经把它挪走了，旧申请若继续留在待审队列，
     * 审批通过会再次搬动同一课次（覆盖教务刚拖好的时间），拒绝又只是走过场。</p>
     *
     * @return 失效的调课申请条数
     */
    public int invalidatePendingAdjustRequests(ScheduleLesson lesson, String cause) {
        if (lesson == null || lesson.getId() == null || scheduleAdjustRequestMapper == null) {
            return 0;
        }
        String reasonText = (cause == null || cause.isBlank()) ? "课次已失效" : cause.trim();
        List<com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest> pendingAdjusts =
                scheduleAdjustRequestMapper.selectList(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<
                                com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest>()
                                .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getLessonId,
                                        lesson.getId())
                                .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getStatus, 1));
        if (pendingAdjusts.isEmpty()) {
            return 0;
        }
        scheduleAdjustRequestMapper.update(null,
                new LambdaUpdateWrapper<com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest>()
                        .in(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getId,
                                pendingAdjusts.stream()
                                        .map(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getId)
                                        .toList())
                        .eq(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getStatus, 1)
                        .set(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getStatus, 4)
                        .set(com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest::getAuditRemark,
                                reasonText + "，调课申请自动失效"));
        if (notificationService != null) {
            for (com.pzhu.eduadmin.modules.schedule.entity.ScheduleAdjustRequest req : pendingAdjusts) {
                notifyRequestInvalid(req.getApplicantId(), "调课申请已失效",
                        "你为「" + lesson.getLessonDate() + " " + lesson.getStartTime() + "」课次提交的调课申请"
                                + "（原因：" + (req.getReason() == null ? "未填写" : req.getReason())
                                + "）已因" + reasonText + "而自动失效，如需调整请联系教务重新排课。",
                        "ADJUST_INVALID:" + req.getId() + ":");
            }
        }
        return pendingAdjusts.size();
    }

    /** 失效通知统一走 sendOnce 幂等；通知失败不影响结课主流程。 */
    private void notifyRequestInvalid(Long userId, String title, String content, String dedupeKey) {
        if (userId == null) {
            return;
        }
        try {
            com.pzhu.eduadmin.modules.notification.entity.Notification n =
                    new com.pzhu.eduadmin.modules.notification.entity.Notification();
            n.setType("SCHEDULE_CHANGE");
            n.setTitle(title);
            n.setContent(content);
            notificationService.sendOnce(userId, n, dedupeKey);
        } catch (Exception e) {
            log.warn("申请失效通知发送失败: userId={}, dedupeKey={}", userId, dedupeKey, e);
        }
    }

    /**
     * 手动确认结课（教师/教务）。
     * 仅允许对已开课（当前时间 >= 课次开始时间）的待上课/已完成课次操作；已完成幂等返回。
     */
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ScheduleLesson confirmComplete(Long lessonId) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在或已删除");
        }
        checkTeacherOwnership(lesson);
        if (Integer.valueOf(2).equals(lesson.getStatus())) {
            return lesson;
        }
        if (Integer.valueOf(3).equals(lesson.getStatus()) || Integer.valueOf(4).equals(lesson.getStatus())) {
            throw new BusinessException(409, "已取消/已调课课次不能确认结课");
        }
        if (!hasStarted(lesson)) {
            throw new BusinessException(409, "课次尚未开始，不能提前结课");
        }
        int updated = scheduleLessonMapper.update(null,
                new LambdaUpdateWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getId, lessonId)
                        .eq(ScheduleLesson::getStatus, 1)
                        .set(ScheduleLesson::getStatus, 2)
                        .set(ScheduleLesson::getCompleteTime, LocalDateTime.now()));
        if (updated == 0) {
            ScheduleLesson latest = scheduleLessonMapper.selectById(lessonId);
            if (latest != null && Integer.valueOf(2).equals(latest.getStatus())) {
                return latest;
            }
            throw new BusinessException(409, "课次状态已变更，请刷新后重试");
        }
        lesson.setStatus(2);
        try {
            operationLogService.log("排课管理", "确认结课（课次id=" + lessonId + "）");
        } catch (Exception ignored) {
            // 日志失败不阻断结课
        }
        // 结课时考勤不全 → 标记待补录并生成教务待办/预警
        try {
            evaluateAttendancePending(lesson);
        } catch (Exception e) {
            log.warn("结课考勤待补录评估失败, lessonId={}", lessonId, e);
        }
        // INC-84：手动确认结课同样要失效该课次上的待审调课/请假单，与定时结路口径一致
        try {
            invalidatePendingRequests(lesson);
        } catch (Exception e) {
            log.warn("结课失效待审申请失败, lessonId={}", lessonId, e);
        }
        return lesson;
    }

    /**
     * 撤销结课：已完成(2) → 待上课(1)，清空结课时间，允许重新录入考勤。
     * 该课次所属月份薪资已确认(2)/已发放(3) 时拒绝，避免结课口径被事后改写。
     * 已回退到待上课时按幂等返回。
     */
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
    public ScheduleLesson revokeComplete(Long lessonId, Long operatorId, String reason) {
        ScheduleLesson lesson = scheduleLessonMapper.selectById(lessonId);
        if (lesson == null) {
            throw new BusinessException(404, "课次不存在或已删除");
        }
        if (Integer.valueOf(1).equals(lesson.getStatus())) {
            return lesson; // 幂等
        }
        if (!Integer.valueOf(2).equals(lesson.getStatus())) {
            throw new BusinessException(409, "仅已完成的课次可撤销结课");
        }
        if (lesson.getTeacherId() != null && lesson.getLessonDate() != null) {
            String month = lesson.getLessonDate().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
            Long confirmed = teacherSalaryMapper.selectCount(
                    new LambdaQueryWrapper<TeacherSalary>()
                            .eq(TeacherSalary::getTeacherId, lesson.getTeacherId())
                            .eq(TeacherSalary::getSalaryMonth, month)
                            .in(TeacherSalary::getStatus, 2, 3));
            if (confirmed != null && confirmed > 0) {
                throw new BusinessException(409, "该课次所在月份薪资已确认/发放，无法撤销结课");
            }
        }
        int updated = scheduleLessonMapper.update(null,
                new LambdaUpdateWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getId, lessonId)
                        .eq(ScheduleLesson::getStatus, 2)
                        .set(ScheduleLesson::getStatus, 1)
                        .set(ScheduleLesson::getCompleteTime, null)
                        .set(ScheduleLesson::getAttendancePending, 0));
        if (updated == 0) {
            ScheduleLesson latest = scheduleLessonMapper.selectById(lessonId);
            if (latest != null && Integer.valueOf(1).equals(latest.getStatus())) {
                return latest;
            }
            throw new BusinessException(409, "课次状态已变更，请刷新后重试");
        }
        lesson.setStatus(1);
        lesson.setCompleteTime(null);
        lesson.setAttendancePending(0);
        operationLogService.logStrict("排课管理",
                "撤销结课（课次id=" + lessonId + "，教师id=" + lesson.getTeacherId()
                        + "，已完成→待上课，原因=" + reason + "）",
                "SCHEDULE_LESSON", lessonId);
        return lesson;
    }

    /**
     * 评估课次考勤是否完整：班级当前活跃学员是否都已有有效考勤（1-4）。
     * 不完整时把 schedule_lesson.attendance_pending 置 1，并在状态由完整变为不完整时
     * 生成教务待办/预警（notify=true）。统计与工作量报表据此展示「已结课未考勤」。
     *
     * <p>统计口径：已作废(5)不算有效考勤；活跃学员为空时不视为待补录。</p>
     */
    public void evaluateAttendancePending(ScheduleLesson lesson) {
        evaluateAttendancePending(lesson, true);
    }

    public void evaluateAttendancePending(ScheduleLesson lesson, boolean notify) {
        if (lesson == null || lesson.getId() == null || lesson.getClassId() == null) return;
        List<ClassStudent> activeStudents = classStudentMapper.selectList(
                new LambdaQueryWrapper<ClassStudent>()
                        .eq(ClassStudent::getClassId, lesson.getClassId())
                        .eq(ClassStudent::getStatus, 1));
        Set<Long> activeIds = activeStudents.stream()
                .map(ClassStudent::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet());
        int pending = 0;
        List<String> missingNames = Collections.emptyList();
        if (!activeIds.isEmpty()) {
            List<Attendance> records = attendanceMapper.selectList(
                    new LambdaQueryWrapper<Attendance>()
                            .eq(Attendance::getLessonId, lesson.getId())
                            .in(Attendance::getStudentId, activeIds)
                            .in(Attendance::getStatus, List.of(1, 2, 3, 4)));
            Set<Long> checkedIds = records.stream()
                    .map(Attendance::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet());
            Set<Long> missingIds = activeIds.stream()
                    .filter(id -> !checkedIds.contains(id)).collect(Collectors.toSet());
            if (!missingIds.isEmpty()) {
                pending = 1;
                Map<Long, String> names = studentMapper.selectBatchIds(missingIds).stream()
                        .collect(Collectors.toMap(Student::getId, Student::getName, (a, b) -> a));
                missingNames = missingIds.stream()
                        .map(id -> names.getOrDefault(id, "学员" + id))
                        .collect(Collectors.toList());
            }
        }
        Integer before = lesson.getAttendancePending();
        scheduleLessonMapper.update(null,
                new LambdaUpdateWrapper<ScheduleLesson>()
                        .eq(ScheduleLesson::getId, lesson.getId())
                        .set(ScheduleLesson::getAttendancePending, pending));
        lesson.setAttendancePending(pending);
        // 仅在首次由完整变为待补录时提醒，避免每次提交考勤重复轰炸
        if (pending == 1 && notify && !Integer.valueOf(1).equals(before) && reminderService != null) {
            try {
                reminderService.notifyAttendancePending(lesson.getId(), lesson.getLessonDate(), missingNames);
            } catch (Exception e) {
                log.warn("考勤待补录提醒发送失败, lessonId={}", lesson.getId(), e);
            }
        }
    }

    /** 兼容历史课次无开始时间：有日期时按日期判断；否则放行，交由状态机兜底。 */
    private boolean hasStarted(ScheduleLesson lesson) {
        if (lesson.getLessonDate() == null) {
            return true;
        }
        LocalDateTime start = lesson.getStartTime() != null
                ? LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime())
                : lesson.getLessonDate().atStartOfDay();
        return !start.isAfter(LocalDateTime.now());
    }

    private void checkTeacherOwnership(ScheduleLesson lesson) {
        LoginUser loginUser = CurrentUserHolder.get();
        if (loginUser == null) {
            throw new BusinessException(401, "未获取到用户上下文，请重新登录");
        }
        if ("TEACHER".equals(loginUser.getRoleCode())
                && !loginUser.getUserId().equals(lesson.getTeacherId())) {
            throw new BusinessException(403, "该课次不属于您，无法操作");
        }
    }
}
