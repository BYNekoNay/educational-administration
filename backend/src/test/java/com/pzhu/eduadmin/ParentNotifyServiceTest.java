package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.attendance.entity.Attendance;
import com.pzhu.eduadmin.modules.attendance.entity.LeaveRequest;
import com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.exam.entity.ExamSignup;
import com.pzhu.eduadmin.modules.finance.entity.LessonAccount;
import com.pzhu.eduadmin.modules.finance.entity.RefundRecord;
import com.pzhu.eduadmin.modules.finance.mapper.LessonAccountMapper;
import com.pzhu.eduadmin.modules.learning.entity.Homework;
import com.pzhu.eduadmin.modules.learning.entity.HomeworkSubmission;
import com.pzhu.eduadmin.modules.notification.entity.Notification;
import com.pzhu.eduadmin.modules.notification.service.NotificationService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ParentNotifyService 单元测试（1A 补齐）。
 * 覆盖：四类业务事件 + 作业批改 + 考级发证的收件人、dedupe key、异常隔离。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("家长站内通知聚合服务")
class ParentNotifyServiceTest {

    @Mock private NotificationService notificationService;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private ClassGroupMapper classGroupMapper;
    @Mock private com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper classStudentMapper;
    @Mock private LessonAccountMapper lessonAccountMapper;
    @Mock private EntityNameResolver nameResolver;
    @Mock private com.pzhu.eduadmin.modules.system.service.SysConfigService sysConfigService;
    @Mock private com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper classroomMapper;

    private ParentNotifyService service;

    @BeforeEach
    void setUp() {
        service = new ParentNotifyService(notificationService, parentStudentMapper,
                scheduleLessonMapper, classGroupMapper, classStudentMapper, lessonAccountMapper,
                nameResolver, sysConfigService, classroomMapper);
        lenient().when(sysConfigService.getInt(org.mockito.ArgumentMatchers.eq("enrollment.hold_hours"),
                org.mockito.ArgumentMatchers.anyInt())).thenReturn(24);
        // 两个绑定家长 7 / 9
        lenient().when(parentStudentMapper.selectList(any())).thenReturn(List.of(
                parentStudent(7L, 5L), parentStudent(9L, 5L)));
        lenient().when(nameResolver.getStudentName(5L)).thenReturn("张小明");
        lenient().when(nameResolver.getCourseName(10L)).thenReturn("钢琴基础");
        lenient().when(notificationService.sendOnce(anyLong(), any(Notification.class), anyString()))
                .thenReturn(true);
    }

    private ParentStudent parentStudent(Long parentId, Long studentId) {
        ParentStudent ps = new ParentStudent();
        ps.setParentUserId(parentId);
        ps.setStudentId(studentId);
        return ps;
    }

    // ==================== 考勤扣课时 ====================

    @Test
    @DisplayName("考勤到课：逐绑定家长发送，dedupe key 含课次/学员/状态/家长")
    void notifyAttendance_sendsPerParentWithDedupe() {
        Attendance a = new Attendance();
        a.setId(88L);
        a.setLessonId(1L);
        a.setStudentId(5L);
        a.setStatus(1);
        a.setDeductLessons(BigDecimal.ONE);

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(1L);
        lesson.setClassId(100L);
        when(scheduleLessonMapper.selectByIdsIncludeDeleted(any())).thenReturn(List.of(lesson));
        when(classGroupMapper.selectCourseIdByIdIncludeDeleted(100L)).thenReturn(10L);
        LessonAccount account = new LessonAccount();
        account.setRemainingLessons(new BigDecimal("8.00"));
        when(lessonAccountMapper.selectOne(any())).thenReturn(account);

        service.notifyAttendance(a);

        // INC-104：去重键在 lesson/student/status 之后追加「本次扣减 + 剩余课时 + 打卡时间」，
        // 保证同一课次「改判→改回」的第二次扣减不会再被 sendOnce 吞掉
        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("ATTEND:1:5:1:1:"));
        verify(notificationService).sendOnce(eq(7L), any(Notification.class),
                startsWith("ATTEND:1:5:1:1:"));
        verify(notificationService).sendOnce(eq(9L), any(Notification.class),
                startsWith("ATTEND:1:5:1:1:"));
    }

    @Test
    @DisplayName("考勤请假/缺勤不扣课时：不发通知")
    void notifyAttendance_skipsNonDeductStatus() {
        Attendance a = new Attendance();
        a.setLessonId(1L);
        a.setStudentId(5L);
        a.setStatus(3);
        a.setDeductLessons(BigDecimal.ZERO);

        service.notifyAttendance(a);

        verify(notificationService, never()).sendOnce(anyLong(), any(Notification.class), anyString());
    }

    @Test
    @DisplayName("考勤通知异常隔离：课次查询抛异常不上抛")
    void notifyAttendance_isolatesExceptions() {
        Attendance a = new Attendance();
        a.setLessonId(1L);
        a.setStudentId(5L);
        a.setStatus(1);
        when(scheduleLessonMapper.selectByIdsIncludeDeleted(any()))
                .thenThrow(new RuntimeException("db down"));

        assertThatCode(() -> service.notifyAttendance(a)).doesNotThrowAnyException();
        verify(notificationService, never()).sendOnce(anyLong(), any(Notification.class), anyString());
    }

    // ==================== 请假审批 ====================

    @Test
    @DisplayName("请假审批：只通知提交请假的家长本人，key 含审批状态")
    void notifyLeaveAudit_notifiesSubmitterOnly() {
        LeaveRequest lr = new LeaveRequest();
        lr.setId(66L);
        lr.setParentUserId(7L);
        lr.setStudentId(5L);
        lr.setLessonDate(LocalDate.of(2026, 12, 1));
        lr.setStatus(2);
        lr.setAuditRemark("情况属实，同意");

        service.notifyLeaveAudit(lr);

        verify(notificationService, times(1)).sendOnce(eq(7L), any(Notification.class),
                eq("LEAVE_AUDIT:66:2"));
        verify(notificationService, never()).sendOnce(eq(9L), any(Notification.class), anyString());
    }

    // ==================== 报名审核 ====================

    @Test
    @DisplayName("报名审核：parentUserId 为空时回退学员绑定家长")
    void notifyEnrollmentAudit_fallsBackToBoundParents() {
        Enrollment e = new Enrollment();
        e.setId(33L);
        e.setStudentId(5L);
        e.setCourseId(10L);
        e.setParentUserId(null);
        e.setStatus(2);

        service.notifyEnrollmentAudit(e);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("ENROLL_AUDIT:33:2:"));
    }

    @Test
    @DisplayName("报名审核：有发起家长时只通知发起人，不重复发绑定家长")
    void notifyEnrollmentAudit_prefersEnrollmentParent() {
        Enrollment e = new Enrollment();
        e.setId(34L);
        e.setStudentId(5L);
        e.setCourseId(10L);
        e.setParentUserId(7L);
        e.setStatus(4);
        e.setAuditRemark("时间冲突");

        service.notifyEnrollmentAudit(e);

        verify(notificationService, times(1)).sendOnce(eq(7L), any(Notification.class),
                eq("ENROLL_AUDIT:34:4:7"));
        verify(notificationService, never()).sendOnce(eq(9L), any(Notification.class), anyString());
    }

    // ==================== 作业批改（1B） ====================

    @Test
    @DisplayName("作业批改：逐绑定家长发送，key 幂等含 submissionId")
    void notifyHomeworkReviewed_dedupesPerParent() {
        HomeworkSubmission s = new HomeworkSubmission();
        s.setId(101L);
        s.setStudentId(5L);
        s.setScore("A");
        s.setTeacherComment("完成质量高");

        service.notifyHomeworkReviewed(s);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("HOMEWORK_REVIEW:101:"));
        verify(notificationService).sendOnce(eq(7L), any(Notification.class),
                eq("HOMEWORK_REVIEW:101:7"));
    }

    // ==================== 作业布置（V37 截止时间提醒） ====================

    @Test
    @DisplayName("作业布置：deadline 非空时通知该班级绑定家长，dedupe 含作业 ID")
    void notifyHomeworkAssigned_sendsToClassParentsOnce() {
        Homework homework = new Homework();
        homework.setId(123L);
        homework.setLessonId(8L);
        homework.setDeadline(java.time.LocalDateTime.of(2026, 12, 20, 18, 0));
        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(8L);
        lesson.setClassId(100L);
        com.pzhu.eduadmin.modules.course.entity.ClassStudent cs =
                new com.pzhu.eduadmin.modules.course.entity.ClassStudent();
        cs.setClassId(100L);
        cs.setStudentId(5L);
        cs.setStatus(1);
        when(scheduleLessonMapper.selectById(8L)).thenReturn(lesson);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(cs));
        when(nameResolver.getClassName(100L)).thenReturn("美术周末A班");

        service.notifyHomeworkAssigned(homework);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                org.mockito.ArgumentMatchers.startsWith("HOMEWORK_ASSIGN:123:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        assertThat(captor.getAllValues().get(0).getContent())
                .contains("美术周末A班").contains("2026-12-20 18:00");
        assertThat(captor.getAllValues().get(0).getType()).isEqualTo("HOMEWORK_ASSIGNED");
    }

    @Test
    @DisplayName("作业布置：deadline 为空时不发送提醒")
    void notifyHomeworkAssigned_skipsWithoutDeadline() {
        Homework homework = new Homework();
        homework.setId(124L);
        homework.setLessonId(8L);

        service.notifyHomeworkAssigned(homework);

        verify(notificationService, never()).sendOnce(anyLong(), any(Notification.class), anyString());
    }

    // ==================== 考级发证（1B） ====================

    @Test
    @DisplayName("考级发证：逐绑定家长发送，key 幂等含 signupId")
    void notifyExamCertIssued_dedupesPerParent() {
        ExamSignup signup = new ExamSignup();
        signup.setId(202L);
        signup.setStudentId(5L);
        signup.setExamName("美术一级");
        signup.setScore(new BigDecimal("85.50"));
        signup.setCertificateNo("MZ2026-YJ-001");

        service.notifyExamCertIssued(signup);

        // INC-141：去重键加入发证批次（无发证时间时退回证书编号），换证/撤销后重发不再被吞
        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("EXAM_CERT:202:MZ2026-YJ-001:"));
        verify(notificationService).sendOnce(eq(9L), any(Notification.class),
                eq("EXAM_CERT:202:MZ2026-YJ-001:9"));
    }

    @Test
    @DisplayName("考级发证：项目名已含「考级」时不重复拼接")
    void notifyExamCertIssued_avoidsDuplicateExamWord() {
        ExamSignup signup = new ExamSignup();
        signup.setId(203L);
        signup.setStudentId(5L);
        signup.setExamName("钢琴考级");
        signup.setCertificateNo("MZ2026-YJ-002");

        service.notifyExamCertIssued(signup);

        // INC-143：未携带证书文件时不得再承诺「可查看或下载」，改为「电子文件待上传」
        verify(notificationService).sendOnce(eq(9L), argThat(n ->
                        n.getContent().contains("「钢琴考级」证书已颁发")
                                && !n.getContent().contains("考级考级")
                                && n.getContent().contains("电子文件待机构上传")),
                eq("EXAM_CERT:203:MZ2026-YJ-002:9"));
    }

    // ==================== 退费审核 ====================

    @Test
    @DisplayName("退费审核：通知绑定家长，key 含审核状态")
    void notifyRefundAudit_notifiesBoundParents() {
        RefundRecord r = new RefundRecord();
        r.setId(55L);
        r.setStudentId(5L);
        r.setStatus(2);
        r.setAmount(new BigDecimal("1200"));
        r.setAuditRemark("同意退费");

        service.notifyRefundAudit(r);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("REFUND_AUDIT:55:2:"));
    }

    // ==================== 通用：异常隔离 ====================

    @Test
    @DisplayName("sendOnce 抛异常不向上传播（逐家长隔离）")
    void sendOnceFailure_isIsolated() {
        HomeworkSubmission s = new HomeworkSubmission();
        s.setId(102L);
        s.setStudentId(5L);
        when(notificationService.sendOnce(anyLong(), any(Notification.class), anyString()))
                .thenThrow(new RuntimeException("insert failed"));

        assertThatCode(() -> service.notifyHomeworkReviewed(s)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("家长通知内容包含学员名与关键业务字段，两个家长各收一份")
    void notificationContent_carriesBusinessFields() {
        HomeworkSubmission s = new HomeworkSubmission();
        s.setId(103L);
        s.setStudentId(5L);
        s.setScore("B+");
        s.setTeacherComment("书写工整");

        service.notifyHomeworkReviewed(s);

        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        org.mockito.ArgumentCaptor<String> keyCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(notificationService, atLeastOnce())
                .sendOnce(anyLong(), captor.capture(), keyCaptor.capture());
        List<Notification> sent = captor.getAllValues();
        assertThat(sent).isNotEmpty();
        assertThat(sent.get(0).getContent()).contains("张小明").contains("B+").contains("书写工整");
        assertThat(sent.get(0).getType()).isEqualTo("HOMEWORK_REVIEWED");
        // 逐家长一份，dedupe key 各自带家长 id
        assertThat(keyCaptor.getAllValues())
                .containsExactlyInAnyOrder("HOMEWORK_REVIEW:103:7", "HOMEWORK_REVIEW:103:9");
    }

    // ==================== 课堂瞬间 / 成长报告（V21） ====================

    @Test
    @DisplayName("课堂瞬间：通知该班在读学员的全部家长，dedupe 含瞬间 ID")
    void notifyClassMoment_sendsToClassParents() {
        com.pzhu.eduadmin.modules.learning.entity.ClassMoment moment =
                new com.pzhu.eduadmin.modules.learning.entity.ClassMoment();
        moment.setId(55L);
        moment.setClassId(100L);
        moment.setTeacherId(4L);
        moment.setContent("今天完成秋色主题创作");
        com.pzhu.eduadmin.modules.course.entity.ClassStudent cs = new com.pzhu.eduadmin.modules.course.entity.ClassStudent();
        cs.setClassId(100L);
        cs.setStudentId(5L);
        cs.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(cs));
        when(nameResolver.getClassName(100L)).thenReturn("美术周末A班");

        service.notifyClassMoment(moment);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                org.mockito.ArgumentMatchers.startsWith("CLASS_MOMENT:55:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        assertThat(captor.getAllValues().get(0).getContent()).contains("美术周末A班").contains("秋色");
        assertThat(captor.getAllValues().get(0).getType()).isEqualTo("CLASS_MOMENT");
    }

    @Test
    @DisplayName("成长报告发布：dedupe 含 reportId + version，重算后再次发布可再次提醒")
    void notifyGrowthReportPublished_dedupeIncludesVersion() {
        com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport report =
                new com.pzhu.eduadmin.modules.learning.entity.StudentGrowthReport();
        report.setId(77L);
        report.setStudentId(5L);
        report.setPeriodType(1);
        report.setPeriodStart(java.time.LocalDate.of(2026, 9, 1));
        report.setPeriodEnd(java.time.LocalDate.of(2026, 9, 30));
        report.setVersion(3);
        when(nameResolver.getStudentName(5L)).thenReturn("张小明");

        service.notifyGrowthReportPublished(report);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                org.mockito.ArgumentMatchers.startsWith("GROWTH_REPORT:77:V3:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        assertThat(captor.getAllValues().get(0).getContent()).contains("张小明").contains("2026年9月");
        assertThat(captor.getAllValues().get(0).getType()).isEqualTo("GROWTH_REPORT");
    }

    @Test
    @DisplayName("代课通知：按班级在读学员家长发送，dedupe 含新课次与请假单")
    void notifySubstitute_notifiesClassParentsWithDedupe() {
        com.pzhu.eduadmin.modules.course.entity.ClassStudent cs =
                new com.pzhu.eduadmin.modules.course.entity.ClassStudent();
        cs.setStudentId(5L);
        cs.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(cs));
        when(nameResolver.getClassName(3L)).thenReturn("美术周末A班");
        when(nameResolver.getUserDisplayName(4L)).thenReturn("张老师");
        when(nameResolver.getUserDisplayName(16L)).thenReturn("周老师");

        ScheduleLesson oldLesson = new ScheduleLesson();
        oldLesson.setId(10L);
        oldLesson.setTeacherId(4L);
        ScheduleLesson newLesson = new ScheduleLesson();
        newLesson.setId(99L);
        newLesson.setClassId(3L);
        newLesson.setTeacherId(16L);
        newLesson.setLessonDate(java.time.LocalDate.of(2026, 12, 5));
        newLesson.setStartTime(java.time.LocalTime.of(9, 0));
        newLesson.setEndTime(java.time.LocalTime.of(10, 30));

        service.notifySubstitute(oldLesson, newLesson, 8L);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                org.mockito.ArgumentMatchers.startsWith("SUBSTITUTE:99:L8:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        assertThat(captor.getAllValues().get(0).getContent())
                .contains("张老师").contains("周老师").contains("美术周末A班");
        assertThat(captor.getAllValues().get(0).getType()).isEqualTo("LESSON_SUBSTITUTE");
    }

    // ==================== 排课变更 / 财务结果（A4） ====================

    /** 班级在读学员（学员 5 在班），配合 setUp 的家长绑定 [7,9] 构成收件人。 */
    private void givenClassParentRecipients() {
        com.pzhu.eduadmin.modules.course.entity.ClassStudent cs =
                new com.pzhu.eduadmin.modules.course.entity.ClassStudent();
        cs.setStudentId(5L);
        cs.setStatus(1);
        when(classStudentMapper.selectList(any())).thenReturn(List.of(cs));
    }

    @Test
    @DisplayName("排课新增：按班级在读学员家长发送，dedupe 含课次ID（A4）")
    void notifyLessonCreated_notifiesClassParents() {
        givenClassParentRecipients();
        when(nameResolver.getClassName(3L)).thenReturn("主持B班");
        when(nameResolver.getUserDisplayName(4L)).thenReturn("王老师");

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(60L);
        lesson.setClassId(3L);
        lesson.setTeacherId(4L);
        lesson.setLessonDate(java.time.LocalDate.now().plusDays(2));
        lesson.setStartTime(java.time.LocalTime.of(14, 0));
        lesson.setEndTime(java.time.LocalTime.of(15, 30));

        service.notifyLessonCreated(lesson);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("LESSON_CREATE:60:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        Notification n = captor.getValue();
        assertThat(n.getType()).isEqualTo("LESSON_CREATED");
        assertThat(n.getTitle()).isEqualTo("新课次安排");
        assertThat(n.getContent()).contains("主持B班").contains("王老师");
    }

    @Test
    @DisplayName("排课调整：逐项列出日期/时间/教师变更（A4）")
    void notifyLessonUpdated_listsChanges() {
        givenClassParentRecipients();
        when(nameResolver.getClassName(3L)).thenReturn("主持B班");
        when(nameResolver.getUserDisplayName(4L)).thenReturn("王老师");
        when(nameResolver.getUserDisplayName(6L)).thenReturn("李老师");

        ScheduleLesson before = new ScheduleLesson();
        before.setId(61L);
        before.setClassId(3L);
        before.setTeacherId(4L);
        before.setLessonDate(java.time.LocalDate.now().plusDays(2));
        before.setStartTime(java.time.LocalTime.of(14, 0));
        before.setEndTime(java.time.LocalTime.of(15, 30));

        ScheduleLesson after = new ScheduleLesson();
        after.setId(61L);
        after.setClassId(3L);
        after.setTeacherId(6L);
        after.setLessonDate(java.time.LocalDate.now().plusDays(3));
        after.setStartTime(java.time.LocalTime.of(16, 0));
        after.setEndTime(java.time.LocalTime.of(17, 30));

        service.notifyLessonUpdated(before, after);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("LESSON_UPDATE:61:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        Notification n = captor.getValue();
        assertThat(n.getType()).isEqualTo("SCHEDULE_CHANGE");
        assertThat(n.getTitle()).isEqualTo("课程调整通知");
        assertThat(n.getContent())
                .contains("主持B班")
                .contains("日期").contains("时间").contains("教师")
                .contains("王老师").contains("李老师");
    }

    @Test
    @DisplayName("排课调整：排课要素无变化 → 不打扰家长（A4）")
    void notifyLessonUpdated_skipsWhenNoChange() {
        ScheduleLesson before = new ScheduleLesson();
        before.setId(62L);
        before.setClassId(3L);
        before.setLessonDate(java.time.LocalDate.now().plusDays(2));
        before.setStartTime(java.time.LocalTime.of(14, 0));
        before.setEndTime(java.time.LocalTime.of(15, 30));
        ScheduleLesson after = new ScheduleLesson();
        after.setId(62L);
        after.setClassId(3L);
        after.setLessonDate(java.time.LocalDate.now().plusDays(2));
        after.setStartTime(java.time.LocalTime.of(14, 0));
        after.setEndTime(java.time.LocalTime.of(15, 30));

        service.notifyLessonUpdated(before, after);

        verify(notificationService, never()).sendOnce(anyLong(), any(Notification.class), anyString());
    }

    @Test
    @DisplayName("课次取消：通知班级家长，dedupe 含课次ID（A4）")
    void notifyLessonCancelled_notifiesClassParents() {
        givenClassParentRecipients();
        when(nameResolver.getClassName(3L)).thenReturn("主持B班");

        ScheduleLesson lesson = new ScheduleLesson();
        lesson.setId(63L);
        lesson.setClassId(3L);
        lesson.setLessonDate(java.time.LocalDate.now().plusDays(2));
        lesson.setStartTime(java.time.LocalTime.of(14, 0));
        lesson.setEndTime(java.time.LocalTime.of(15, 30));

        service.notifyLessonCancelled(lesson);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("LESSON_CANCEL:63:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        Notification n = captor.getValue();
        assertThat(n.getType()).isEqualTo("LESSON_CANCELLED");
        assertThat(n.getTitle()).isEqualTo("课次取消通知");
        assertThat(n.getContent()).contains("主持B班").contains("已取消");
    }

    @Test
    @DisplayName("缴费登记：通知学员绑定家长，含课程/金额/课时/收据号（A4）")
    void notifyPaymentRecorded_notifiesBoundParents() {
        com.pzhu.eduadmin.modules.finance.entity.PaymentRecord record =
                new com.pzhu.eduadmin.modules.finance.entity.PaymentRecord();
        record.setId(300L);
        record.setStudentId(5L);
        record.setCourseId(10L);
        record.setAmount(new BigDecimal("3600.00"));
        record.setLessonCount(new BigDecimal("24"));
        record.setReceiptNo("R20261214001");

        service.notifyPaymentRecorded(record);

        verify(notificationService, times(2)).sendOnce(anyLong(), any(Notification.class),
                contains("PAYMENT_RECORDED:300:"));
        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService, atLeastOnce()).sendOnce(anyLong(), captor.capture(), anyString());
        Notification n = captor.getValue();
        assertThat(n.getType()).isEqualTo("PAYMENT_RECORDED");
        assertThat(n.getTitle()).isEqualTo("缴费登记通知");
        assertThat(n.getContent())
                .contains("钢琴基础")
                .contains("缴费已登记")
                .contains("24")
                .contains("R20261214001");
    }

    /**
     * INC-149：待审核报名超时关闭，此前复用「超时未缴费」通知，
     * 家长收到的是自己漏缴费的误导文案（他根本没通过审核，没有待付的款）。
     */
    @Test
    @DisplayName("INC-149：待审核超时有独立文案与去重键")
    void notifyEnrollmentReviewClosed_usesOwnCopyAndKey() {
        Enrollment e = new Enrollment();
        e.setId(500L);
        e.setStudentId(5L);
        e.setCourseId(10L);
        e.setParentUserId(7L);

        service.notifyEnrollmentReviewClosed(e, 7);

        org.mockito.ArgumentCaptor<Notification> captor =
                org.mockito.ArgumentCaptor.forClass(Notification.class);
        verify(notificationService).sendOnce(eq(7L), captor.capture(),
                startsWith("ENROLL_REVIEW_CLOSED:500:"));
        Notification n = captor.getValue();
        assertThat(n.getType()).isEqualTo("ENROLLMENT_REVIEW_CLOSED");
        assertThat(n.getTitle()).isEqualTo("报名申请已关闭");
        assertThat(n.getContent()).contains("7 天内完成审核").doesNotContain("未缴费");
    }

    @Test
    @DisplayName("INC-149：留位超时仍用「未缴费」文案，两类通知互不吞并")
    void notifyEnrollmentExpired_keepsPaymentCopy() {
        Enrollment e = new Enrollment();
        e.setId(501L);
        e.setStudentId(5L);
        e.setCourseId(10L);
        e.setParentUserId(7L);

        service.notifyEnrollmentExpired(e);

        verify(notificationService).sendOnce(eq(7L), any(Notification.class),
                startsWith("ENROLL_EXPIRE:501:"));
    }
}
