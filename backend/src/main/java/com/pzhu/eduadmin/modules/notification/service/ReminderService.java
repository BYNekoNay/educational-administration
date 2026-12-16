package com.pzhu.eduadmin.modules.notification.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.system.service.SysConfigService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReminderService {

    private final ScheduleLessonMapper scheduleLessonMapper;
    private final ClassStudentMapper classStudentMapper;
    private final ParentStudentMapper parentStudentMapper;
    private final LessonAccountMapper lessonAccountMapper;
    private final NotificationService notificationService;
    private final SysConfigService sysConfigService;
    private final UserMapper userMapper;

    @Scheduled(cron = "0 */10 * * * ?", zone = "Asia/Shanghai")
    public void sendLessonReminders() {
        try {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime deadline = now.plusMinutes(
                    sysConfigService.getInt("reminder.lesson_ahead_max_minutes", 120));
            int minAheadMinutes = sysConfigService.getInt("reminder.lesson_ahead_min_minutes", 30);
            List<ScheduleLesson> lessons = scheduleLessonMapper.selectList(
                    new LambdaQueryWrapper<ScheduleLesson>()
                            .eq(ScheduleLesson::getLessonDate, now.toLocalDate())
                            .eq(ScheduleLesson::getStatus, 1));

            for (ScheduleLesson lesson : lessons) {
                try {
                    if (lesson.getStartTime() == null) continue;
                    LocalDateTime start = LocalDateTime.of(lesson.getLessonDate(), lesson.getStartTime());
                    if (start.isBefore(now.plusMinutes(minAheadMinutes)) || start.isAfter(deadline)) continue;

                    String content = NotificationTemplates.format(
                            NotificationTemplates.CLASS_REMINDER, lesson.getLessonDate(), lesson.getStartTime());
                    if (lesson.getTeacherId() != null) {
                        sendOnce(lesson.getTeacherId(), "CLASS_REMINDER", "上课提醒", content, lesson.getId());
                    }

                    Set<Long> studentIds = classStudentMapper.selectList(
                                    new LambdaQueryWrapper<ClassStudent>()
                                            .eq(ClassStudent::getClassId, lesson.getClassId())
                                            .eq(ClassStudent::getStatus, 1))
                            .stream().map(ClassStudent::getStudentId).collect(Collectors.toSet());
                    for (Long parentId : parentUserIds(studentIds)) {
                        sendOnce(parentId, "CLASS_REMINDER", "上课提醒", content, lesson.getId());
                    }
                } catch (Exception e) {
                    log.error("上课提醒发送失败, lessonId={}", lesson.getId(), e);
                }
            }
        } catch (Exception e) {
            log.error("定时任务 sendLessonReminders 执行异常", e);
        }
    }

    @Scheduled(cron = "0 0 9 * * ?", zone = "Asia/Shanghai")
    public void sendLessonExpiryReminders() {
        try {
            LocalDate today = LocalDate.now();
            int expiryWarningDays = sysConfigService.getInt("reminder.expiry_warning_days", 7);
            BigDecimal lowLessonThreshold = sysConfigService.getDecimal(
                    "reminder.low_lesson_threshold", new BigDecimal("3"));
            // 条件: 剩余课时>=0 且 ((有到期日且 7 天内到期或已过期) 或 剩余课时<=阈值)。
            // 阈值包含 0：课时耗尽后仍需提醒续费（此前 >0 会漏掉刚好扣完的账户）。
            // 去掉 expireDate>=today 下限，否则已过期但剩余课时>3 的账户两个分支都不命中，
            // 与 M30「已过期但有剩余课时仍需通知家长」的意图矛盾。
            List<LessonAccount> accounts = lessonAccountMapper.selectList(
                    new LambdaQueryWrapper<LessonAccount>()
                            .ge(LessonAccount::getRemainingLessons, BigDecimal.ZERO)
                            .and(w -> w
                                    .and(inner -> inner
                                            .isNotNull(LessonAccount::getExpireDate)
                                            .le(LessonAccount::getExpireDate, today.plusDays(expiryWarningDays)))
                                    .or()
                                    .le(LessonAccount::getRemainingLessons, lowLessonThreshold)
                            ));

            for (LessonAccount account : accounts) {
                try {
                    // 不再跳过已过期但有剩余课时的账户，家长仍需收到通知
                    String content = NotificationTemplates.format(NotificationTemplates.LESSON_EXPIRY,
                            account.getRemainingLessons(),
                            account.getExpireDate() != null ? "，有效期至 " + account.getExpireDate() : "");
                    // INC-21：标题要跟真实触发原因一致，否则"课时到期提醒"配"仅剩 2 课时"会让家长误解
                    String title = lessonReminderTitle(account, today, expiryWarningDays);
                    for (Long parentId : parentUserIds(Set.of(account.getStudentId()))) {
                        sendOnce(parentId, "LESSON_EXPIRY", title, content, account.getId());
                    }
                } catch (Exception e) {
                    log.error("课时到期提醒发送失败, accountId={}", account.getId(), e);
                }
            }
        } catch (Exception e) {
            log.error("定时任务 sendLessonExpiryReminders 执行异常", e);
        }
    }

    /** 低课时阈值（含 0）。 */
    public BigDecimal getLowBalanceThreshold() {
        return sysConfigService.getDecimal("reminder.low_lesson_threshold", new BigDecimal("3"));
    }

    /**
     * INC-21：按真实触发原因给提醒起标题：
     * 已过期 → 课时已过期；N 天内到期 → 课时到期提醒；否则是余额触发的 → 课时不足提醒。
     */
    private String lessonReminderTitle(LessonAccount account, LocalDate today, int warningDays) {
        if (account.getExpireDate() != null) {
            if (account.getExpireDate().isBefore(today)) {
                return "课时已过期提醒";
            }
            if (!account.getExpireDate().isAfter(today.plusDays(warningDays))) {
                return "课时到期提醒";
            }
        }
        return "课时不足提醒";
    }

    /**
     * 考勤扣课后余额 ≤ 阈值立即通知家长续费（P1）。
     * 去重键按天，避免同一天多次考勤重复轰炸。
     */
    public void notifyLowBalance(LessonAccount account, BigDecimal remainingAfter) {
        if (account == null || remainingAfter == null) return;
        BigDecimal threshold = getLowBalanceThreshold();
        if (remainingAfter.compareTo(threshold) > 0) return;
        String content = NotificationTemplates.format(NotificationTemplates.LOW_BALANCE,
                remainingAfter.stripTrailingZeros().toPlainString(),
                threshold.stripTrailingZeros().toPlainString());
        for (Long parentId : parentUserIds(Set.of(account.getStudentId()))) {
            // INC-144：relatedId 是课时账户 id，必须与欠费通知（relatedId=考勤 id）区分域，否则撞键
            sendOnce(parentId, "LESSON_LOW", "课时不足提醒", content, account.getId(), "LESSON_LOW_ACCT");
        }
    }

    /**
     * 课时不足落欠费后的通知（P1）：家长提醒 + 教务续费任务。
     */
    public void notifyLessonArrear(Long studentId, Long classId, BigDecimal required,
                                   BigDecimal actual, BigDecimal arrear, Long attendanceId) {
        if (arrear == null || arrear.compareTo(BigDecimal.ZERO) <= 0) return;
        String content = NotificationTemplates.format(NotificationTemplates.LESSON_ARREAR,
                required.stripTrailingZeros().toPlainString(),
                actual.stripTrailingZeros().toPlainString(),
                arrear.stripTrailingZeros().toPlainString());
        for (Long parentId : parentUserIds(Set.of(studentId))) {
            // INC-144：type 沿用 LESSON_LOW（前端按类型渲染），但去重键换成 LESSON_ARREAR 域，
            // 不再与「余额不足」的账户 ID 撞键
            sendOnce(parentId, "LESSON_LOW", "课时不足提醒", content, attendanceId, "LESSON_ARREAR");
        }
        // 生成续费任务：通知教务/财务角色，进入待办与通知中心
        List<User> admins = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getStatus, 1)
                        .in(User::getRoleCode, "SUPER_ADMIN", "EDU_ADMIN", "FINANCE"));
        for (User admin : admins) {
            Notification task = new Notification();
            task.setUserId(admin.getId());
            task.setType("RENEWAL_TASK");
            task.setTitle("续费任务：学员课时不足");
            task.setContent(content + (classId != null ? "（班级id=" + classId + "）" : ""));
            task.setRelatedId(attendanceId);
            notificationService.sendOnce(admin.getId(), task,
                    "RENEWAL_TASK:" + admin.getId() + ":" + attendanceId);
        }
    }

    /**
     * 结课考勤待补录预警（P1）：通知教务/超管生成待办，提醒补录缺勤学员考勤。
     * 去重键按天，避免同一天多次触发。
     */
    public void notifyAttendancePending(Long lessonId, LocalDate lessonDate, List<String> missingNames) {
        if (lessonId == null) return;
        String names = missingNames == null || missingNames.isEmpty()
                ? "部分学员" : String.join("、", missingNames);
        String content = NotificationTemplates.format(NotificationTemplates.ATTENDANCE_PENDING,
                lessonDate != null ? lessonDate : "该", names);
        List<User> admins = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getStatus, 1)
                        .in(User::getRoleCode, "SUPER_ADMIN", "EDU_ADMIN"));
        for (User admin : admins) {
            sendOnce(admin.getId(), "ATTENDANCE_PENDING", "结课考勤待补录", content, lessonId);
        }
    }

    private Set<Long> parentUserIds(Set<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) return Collections.emptySet();
        return parentStudentMapper.selectList(
                        new LambdaQueryWrapper<ParentStudent>().in(ParentStudent::getStudentId, studentIds))
                .stream().map(ParentStudent::getParentUserId).collect(Collectors.toSet());
    }

    private void sendOnce(Long userId, String type, String title, String content, Long relatedId) {
        sendOnce(userId, type, title, content, relatedId, null);
    }

    /**
     * @param keyPrefix INC-144：去重键的业务域前缀。{@code relatedId} 取自不同表的主键
     *                  （课时账户 id 与考勤 id 都是各自自增的 BIGINT），裸 ID 会互相撞键——
     *                  同一家长同一天既触发「余额不足」又触发「欠费」时，后者被 sendOnce 幂等直接丢弃。
     */
    private void sendOnce(Long userId, String type, String title, String content, Long relatedId, String keyPrefix) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setType(type);
        notification.setTitle(title);
        notification.setContent(content);
        notification.setRelatedId(relatedId);
        // 去重键含日期，到期提醒每天发送一次而非整个窗口仅一次
        String prefix = keyPrefix != null ? keyPrefix : type;
        notificationService.sendOnce(userId, notification,
                prefix + ":" + userId + ":" + relatedId + ":" + LocalDate.now());
    }
}
