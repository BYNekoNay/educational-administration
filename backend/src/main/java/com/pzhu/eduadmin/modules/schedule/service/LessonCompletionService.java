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

    /** 每 5 分钟扫描一次已结束仍待上课的课次，自动结课。 */
    @Scheduled(cron = "0 */5 * * * ?", zone = "Asia/Shanghai")
    @CacheEvict(cacheNames = {CacheNames.DASHBOARD, CacheNames.RISK_WARNINGS, CacheNames.RISK_SUMMARY}, allEntries = true)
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
                }
            }
            if (updated > 0) {
                log.info("定时结课：{} 条已过结束时间的待上课课次自动置为已完成", updated);
            }
        } catch (Exception e) {
            log.error("定时结课任务执行异常", e);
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
