package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.course.entity.ClassStudent;
import com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ReminderService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("自动提醒服务")
class ReminderServiceTest {

    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassStudentMapper classStudentMapper;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private LessonAccountMapper lessonAccountMapper;
    @Mock private NotificationService notificationService;
    @Mock private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;
    /** INC-157：逾期试听汇总需要按角色找教务。 */
    @Mock private com.pzhu.eduadmin.modules.user.mapper.UserMapper userMapper;

    @InjectMocks private ReminderService reminderService;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(sysConfigService.getInt(
                org.mockito.ArgumentMatchers.eq("reminder.lesson_ahead_max_minutes"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(120);
        org.mockito.Mockito.lenient().when(sysConfigService.getInt(
                org.mockito.ArgumentMatchers.eq("reminder.lesson_ahead_min_minutes"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(30);
        org.mockito.Mockito.lenient().when(sysConfigService.getInt(
                org.mockito.ArgumentMatchers.eq("reminder.expiry_warning_days"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(7);
        org.mockito.Mockito.lenient().when(sysConfigService.getDecimal(
                org.mockito.ArgumentMatchers.eq("reminder.low_lesson_threshold"),
                org.mockito.ArgumentMatchers.any(java.math.BigDecimal.class)))
                .thenReturn(new java.math.BigDecimal("3"));
    }

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(assistant, ScheduleLesson.class);
        TableInfoHelper.initTableInfo(assistant, ClassStudent.class);
        TableInfoHelper.initTableInfo(assistant, ParentStudent.class);
        TableInfoHelper.initTableInfo(assistant, LessonAccount.class);
        TableInfoHelper.initTableInfo(assistant, Notification.class);
        // INC-157：逾期试听汇总涉及的两张表
        TableInfoHelper.initTableInfo(assistant, com.pzhu.eduadmin.modules.lead.entity.TrialBooking.class);
        TableInfoHelper.initTableInfo(assistant, com.pzhu.eduadmin.modules.user.entity.User.class);
    }

    @Test
    @DisplayName("课程开始前向教师和家长发送提醒")
    void sendLessonReminders() {
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(10L);
        lesson.setClassId(20L);
        lesson.setTeacherId(30L);
        LocalDateTime reminderAt = LocalDateTime.now().plusHours(1);
        lesson.setLessonDate(reminderAt.toLocalDate());
        lesson.setStartTime(reminderAt.toLocalTime());
        lesson.setStatus(1);

        ClassStudent enrollment = new ClassStudent();
        enrollment.setClassId(20L);
        enrollment.setStudentId(40L);
        enrollment.setStatus(1);

        ParentStudent binding = new ParentStudent();
        binding.setStudentId(40L);
        binding.setParentUserId(50L);

        when(scheduleLessonMapper.selectList(any())).thenReturn(List.of(lesson));
        when(classStudentMapper.selectList(any())).thenReturn(List.of(enrollment));
        when(parentStudentMapper.selectList(any())).thenReturn(List.of(binding));
        com.pzhu.eduadmin.modules.user.entity.User activeParent = new com.pzhu.eduadmin.modules.user.entity.User();
        activeParent.setId(50L);
        activeParent.setStatus(1);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(activeParent));
        reminderService.sendLessonReminders();

        verify(notificationService, times(2)).sendOnce(any(), any(), any());
    }

    @Test
    @DisplayName("课时即将到期时提醒绑定家长")
    void sendLessonExpiryReminders() {
        LessonAccount account = new LessonAccount();
        account.setId(1L);
        account.setStudentId(40L);
        account.setCourseId(60L);
        account.setRemainingLessons(new BigDecimal("2"));
        account.setExpireDate(LocalDate.now().plusDays(5));

        ParentStudent binding = new ParentStudent();
        binding.setStudentId(40L);
        binding.setParentUserId(50L);

        when(lessonAccountMapper.selectList(any())).thenReturn(List.of(account));
        when(parentStudentMapper.selectList(any())).thenReturn(List.of(binding));
        com.pzhu.eduadmin.modules.user.entity.User activeParent = new com.pzhu.eduadmin.modules.user.entity.User();
        activeParent.setId(50L);
        activeParent.setStatus(1);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(activeParent));
        reminderService.sendLessonExpiryReminders();

        verify(notificationService).sendOnce(any(), any(), any());
    }

    @Test
    @DisplayName("已过期课时账户不发送即将到期提醒")
    void sendLessonExpiryReminders_skipsExpiredAccount() {
        LessonAccount account = new LessonAccount();
        account.setId(2L);
        account.setStudentId(40L);
        account.setRemainingLessons(new BigDecimal("2"));
        account.setExpireDate(LocalDate.now().minusDays(1));

        when(lessonAccountMapper.selectList(any())).thenReturn(List.of(account));

        reminderService.sendLessonExpiryReminders();

        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("INC-157：已过期望日期仍未确认的试听，每日汇总提醒教务（否则被首页过滤后静默消失）")
    void sendOverdueTrialReminders_notifiesEduAdmins() {
        com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialMapper =
                org.mockito.Mockito.mock(com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper.class);
        org.springframework.test.util.ReflectionTestUtils.setField(reminderService, "trialBookingMapper", trialMapper);

        com.pzhu.eduadmin.modules.lead.entity.TrialBooking overdue =
                new com.pzhu.eduadmin.modules.lead.entity.TrialBooking();
        overdue.setId(9L);
        overdue.setStatus(0);
        overdue.setPreferredDate(LocalDate.now().minusDays(3));
        when(trialMapper.selectList(any())).thenReturn(List.of(overdue));

        com.pzhu.eduadmin.modules.user.entity.User edu = new com.pzhu.eduadmin.modules.user.entity.User();
        edu.setId(2L);
        edu.setRoleCode("EDU_ADMIN");
        when(userMapper.selectList(any())).thenReturn(List.of(edu));

        reminderService.sendOverdueTrialReminders();

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationService).sendOnce(eq(2L), captor.capture(),
                org.mockito.ArgumentMatchers.contains("TRIAL_OVERDUE:2:"));
        assertThat(captor.getValue().getType()).isEqualTo("TRIAL_OVERDUE");
        assertThat(captor.getValue().getTitle()).isEqualTo("待确认试听已逾期");
        assertThat(captor.getValue().getContent()).contains("已超过家长填写的期望日期");
    }

    @Test
    @DisplayName("INC-157：没有逾期试听时不产生任何打扰")
    void sendOverdueTrialReminders_quietWhenNone() {
        com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper trialMapper =
                org.mockito.Mockito.mock(com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper.class);
        org.springframework.test.util.ReflectionTestUtils.setField(reminderService, "trialBookingMapper", trialMapper);
        when(trialMapper.selectList(any())).thenReturn(List.of());

        reminderService.sendOverdueTrialReminders();

        verifyNoInteractions(notificationService);
    }
}
