package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.EntityNameResolver;
import com.pzhu.eduadmin.modules.enrollment.entity.Enrollment;
import com.pzhu.eduadmin.modules.enrollment.mapper.EnrollmentMapper;
import com.pzhu.eduadmin.modules.enrollment.service.EnrollmentService;
import com.pzhu.eduadmin.modules.lead.dto.LeadConvertRequest;
import com.pzhu.eduadmin.modules.lead.dto.ParentTrialRequest;
import com.pzhu.eduadmin.modules.lead.entity.LeadFollowUp;
import com.pzhu.eduadmin.modules.lead.entity.LeadInfo;
import com.pzhu.eduadmin.modules.lead.entity.TrialBooking;
import com.pzhu.eduadmin.modules.lead.mapper.LeadFollowUpMapper;
import com.pzhu.eduadmin.modules.lead.mapper.LeadInfoMapper;
import com.pzhu.eduadmin.modules.lead.mapper.TrialBookingMapper;
import com.pzhu.eduadmin.modules.lead.service.LeadServiceImpl;
import com.pzhu.eduadmin.modules.lead.service.TrialServiceImpl;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsServiceImpl;
import com.pzhu.eduadmin.modules.schedule.entity.Classroom;
import com.pzhu.eduadmin.modules.schedule.mapper.ClassroomMapper;
import com.pzhu.eduadmin.modules.schedule.mapper.ScheduleLessonMapper;
import com.pzhu.eduadmin.modules.student.entity.ParentStudent;
import com.pzhu.eduadmin.modules.student.entity.Student;
import com.pzhu.eduadmin.modules.student.mapper.ParentStudentMapper;
import com.pzhu.eduadmin.modules.student.mapper.StudentMapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.UserService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 潜客线索与试听转化（V19）单元测试：
 * 跟进自动推进、一键转正 CAS、试听状态机与线索联动、家长 H5 自动建线索与越权、漏斗口径。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("潜客线索与试听转化闭环")
class LeadTrialTest {

    @Mock private LeadInfoMapper leadInfoMapper;
    @Mock private LeadFollowUpMapper leadFollowUpMapper;
    @Mock private StudentMapper studentMapper;
    @Mock private EnrollmentMapper enrollmentMapper;
    @Mock private EntityNameResolver nameResolver;
    @Mock private UserMapper userMapper;
    @Mock private EnrollmentService enrollmentService;
    @Mock private ParentStudentMapper parentStudentMapper;
    @Mock private UserService userService;

    @Mock private TrialBookingMapper trialBookingMapper;
    @Mock private ParentNotifyService parentNotifyService;
    @Mock private ScheduleLessonMapper scheduleLessonMapper;
    @Mock private com.pzhu.eduadmin.modules.course.mapper.ClassGroupMapper classGroupMapper;
    @Mock private com.pzhu.eduadmin.modules.course.mapper.ClassStudentMapper classStudentMapper;
    @Mock private ClassroomMapper classroomMapper;

    @Mock private com.pzhu.eduadmin.modules.statistics.service.OperationLogService operationLogService;

    private LeadServiceImpl leadService;
    private TrialServiceImpl trialService;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        MapperBuilderAssistant asst = new MapperBuilderAssistant(cfg, "");
        TableInfoHelper.initTableInfo(asst, LeadInfo.class);
        TableInfoHelper.initTableInfo(asst, LeadFollowUp.class);
        TableInfoHelper.initTableInfo(asst, TrialBooking.class);
        TableInfoHelper.initTableInfo(asst, Student.class);
        TableInfoHelper.initTableInfo(asst, Enrollment.class);
        TableInfoHelper.initTableInfo(asst, User.class);
        TableInfoHelper.initTableInfo(asst, ParentStudent.class);
        TableInfoHelper.initTableInfo(asst, Classroom.class);
    }

    @BeforeEach
    void setUp() {
        leadService = new LeadServiceImpl(leadInfoMapper, leadFollowUpMapper,
                studentMapper, enrollmentMapper, nameResolver, userMapper, operationLogService,
                enrollmentService, trialBookingMapper, parentStudentMapper, parentNotifyService, userService);
        trialService = new TrialServiceImpl(trialBookingMapper, leadInfoMapper, userMapper,
                parentNotifyService, scheduleLessonMapper, classGroupMapper, classStudentMapper,
                classroomMapper, nameResolver, operationLogService);
        lenient().when(nameResolver.getStudentName(anyLong())).thenReturn("周子墨");
        lenient().when(nameResolver.getCourseName(anyLong())).thenReturn("主持人班");
        lenient().when(nameResolver.getUserDisplayName(anyLong())).thenReturn("王顾问");
    }

    private LeadInfo lead(Integer status) {
        LeadInfo l = new LeadInfo();
        l.setId(1L);
        l.setStudentName("周子墨");
        l.setParentPhone("13733334444");
        l.setInterestedCourseId(6L);
        l.setStatus(status);
        return l;
    }

    private TrialBooking booking(Integer status) {
        TrialBooking b = new TrialBooking();
        b.setId(9L);
        b.setLeadId(1L);
        b.setParentUserId(7L);
        b.setStudentName("周子墨");
        b.setParentPhone("13733334444");
        b.setCourseId(6L);
        b.setPreferredDate(LocalDate.of(2026, 12, 5));
        b.setStatus(status);
        return b;
    }

    // ==================== 线索跟进 ====================

    @Test
    @DisplayName("新线索跟进：写记录 + CAS 推进 0→1 + 同步 next_follow_up_at")
    void addFollowUp_autoAdvancesNewLead() {
        when(leadInfoMapper.selectById(1L)).thenReturn(lead(0));
        when(leadFollowUpMapper.insert(any(LeadFollowUp.class))).thenReturn(1);
        when(leadInfoMapper.update(any(), any())).thenReturn(1);

        LeadFollowUp fu = new LeadFollowUp();
        fu.setFollowMethod(1);
        fu.setContent("电话沟通，家长感兴趣");
        fu.setNextFollowUpAt(java.time.LocalDateTime.of(2026, 12, 1, 10, 0));

        LeadFollowUp saved = leadService.addFollowUp(1L, fu, 2L);

        assertThat(saved.getLeadId()).isEqualTo(1L);
        assertThat(saved.getOperatorId()).isEqualTo(2L);
        verify(leadFollowUpMapper).insert(any(LeadFollowUp.class));
        // 两次 update：0→1 推进 + next_follow_up_at 同步
        verify(leadInfoMapper, org.mockito.Mockito.times(2)).update(eq(null), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("跟进内容为空：400")
    void addFollowUp_rejectEmptyContent() {
        when(leadInfoMapper.selectById(1L)).thenReturn(lead(0));

        LeadFollowUp fu = new LeadFollowUp();
        fu.setFollowMethod(1);
        fu.setContent("  ");

        assertThatThrownBy(() -> leadService.addFollowUp(1L, fu, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("跟进内容不能为空");
    }

    // ==================== 一键转正 ====================

    @Test
    @DisplayName("一键转正成功：CAS 后建学员 + 可选报名 + 回填 converted_*")
    void convertLead_success() {
        when(leadInfoMapper.selectById(1L)).thenReturn(lead(3));
        // CAS：status 3 → 4 命中
        when(leadInfoMapper.update(any(), any())).thenReturn(1).thenReturn(1);
        // insert 回填主键
        doAnswer(inv -> {
            Student s = inv.getArgument(0);
            s.setId(77L);
            return 1;
        }).when(studentMapper).insert(any(Student.class));
        // 家长解析：无试听预约、手机号无匹配 → 创建家长账号 66
        when(userMapper.selectOne(any())).thenReturn(null);
        User parent = new User();
        parent.setId(66L);
        when(userService.createUser(any())).thenReturn(parent);
        // 复用报名创建逻辑
        when(enrollmentService.create(any(Enrollment.class))).thenAnswer(inv -> {
            Enrollment e = inv.getArgument(0);
            e.setId(88L);
            return e;
        });

        LeadConvertRequest req = new LeadConvertRequest();
        req.setCreateEnrollment(true);
        req.setClassId(300L);

        Map<String, Object> result = leadService.convertLead(1L, req, 2L);

        assertThat(result.get("studentId")).isEqualTo(77L);
        assertThat(result.get("enrollmentId")).isEqualTo(88L);
        // 报名关联意向课程与班级，状态待审核，parent_user_id 写家长
        org.mockito.ArgumentCaptor<Enrollment> captor =
                org.mockito.ArgumentCaptor.forClass(Enrollment.class);
        verify(enrollmentService).create(captor.capture());
        assertThat(captor.getValue().getCourseId()).isEqualTo(6L);
        assertThat(captor.getValue().getClassId()).isEqualTo(300L);
        assertThat(captor.getValue().getStatus()).isEqualTo(1);
        assertThat(captor.getValue().getParentUserId()).isEqualTo(66L);
        // 家长-学员绑定
        verify(parentStudentMapper).insert(any(ParentStudent.class));
        // 新建家长的初始密码为随机 10 位（含字母+数字），且仅在转正响应中一次性返回
        org.mockito.ArgumentCaptor<com.pzhu.eduadmin.modules.user.dto.CreateUserRequest> userCaptor =
                org.mockito.ArgumentCaptor.forClass(com.pzhu.eduadmin.modules.user.dto.CreateUserRequest.class);
        verify(userService).createUser(userCaptor.capture());
        String pwd = userCaptor.getValue().getPassword();
        assertThat(pwd).hasSize(10).matches(".*[A-Za-z].*").matches(".*[0-9].*");
        assertThat(pwd).isNotEqualTo("Edu1" + "123");
        assertThat(result.get("parentInitialPassword")).isEqualTo(pwd);
        verify(parentNotifyService).notifyEnrollmentCreated(any(Enrollment.class));
        // 回填 converted_*
        verify(leadInfoMapper, org.mockito.Mockito.times(2)).update(eq(null), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("CAS 失败（已转化/已关闭）：409 且不建学员")
    void convertLead_rejectWhenCasFails() {
        when(leadInfoMapper.selectById(1L)).thenReturn(lead(4));
        when(leadInfoMapper.update(any(), any())).thenReturn(0);

        assertThatThrownBy(() -> leadService.convertLead(1L, new LeadConvertRequest(), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法重复转正");
        verify(studentMapper, never()).insert(any(Student.class));
    }

    @Test
    @DisplayName("同步报名但未设置意向课程：400")
    void convertLead_rejectNoCourse() {
        when(leadInfoMapper.selectById(1L)).thenReturn(lead(2));
        LeadInfo noCourse = lead(2);
        noCourse.setInterestedCourseId(null);
        when(leadInfoMapper.selectById(1L)).thenReturn(noCourse);

        LeadConvertRequest req = new LeadConvertRequest();
        req.setCreateEnrollment(true);

        assertThatThrownBy(() -> leadService.convertLead(1L, req, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("意向课程");
    }

    // ==================== 试听状态机 ====================

    @Test
    @DisplayName("确认试听：CAS 0→1，线索推进 0→2，通知家长")
    void confirmTrial_success() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(0));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);
        when(leadInfoMapper.update(any(), any())).thenReturn(1);
        com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson lesson =
                new com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson();
        lesson.setId(500L);
        lesson.setClassId(10L);
        lesson.setStatus(1);
        lesson.setLessonDate(LocalDate.now().plusDays(3));
        lesson.setStartTime(java.time.LocalTime.of(10, 0));
        when(scheduleLessonMapper.selectById(500L)).thenReturn(lesson);
        com.pzhu.eduadmin.modules.course.entity.ClassGroup group =
                new com.pzhu.eduadmin.modules.course.entity.ClassGroup();
        group.setId(10L);
        group.setCourseId(6L);
        group.setMaxStudentCount(10);
        when(classGroupMapper.selectById(10L)).thenReturn(group);

        TrialBooking result = trialService.confirmTrial(9L, 500L, 2L);

        assertThat(result.getStatus()).isEqualTo(1);
        assertThat(result.getScheduleId()).isEqualTo(500L);
        // 线索推进（update 调用）
        verify(leadInfoMapper).update(eq(null), any(LambdaUpdateWrapper.class));
        // 通知家长本人
        verify(parentNotifyService).notifyTrialToUser(eq(7L), any(TrialBooking.class), eq("CONFIRMED"));
    }

    @Test
    @DisplayName("非待确认预约不可确认：409")
    void confirmTrial_rejectNotPending() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(2));

        assertThatThrownBy(() -> trialService.confirmTrial(9L, null, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅待确认的预约可确认");
    }

    @Test
    @DisplayName("试听签到：CAS 1→2，线索推进 2→3，记录签到时间与反馈")
    void checkInTrial_success() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(1));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);
        when(leadInfoMapper.update(any(), any())).thenReturn(1);

        TrialBooking result = trialService.checkInTrial(9L, "孩子参与度高", 2L);

        assertThat(result.getStatus()).isEqualTo(2);
        assertThat(result.getCheckedInAt()).isNotNull();
        assertThat(result.getFeedback()).isEqualTo("孩子参与度高");
        verify(leadInfoMapper).update(eq(null), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("待确认预约不可标记爽约：409")
    void noShowTrial_rejectPending() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(0));

        assertThatThrownBy(() -> trialService.noShowTrial(9L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅已确认的预约可标记爽约");
    }

    @Test
    @DisplayName("取消试听：CAS 0/1→4，通知家长")
    void cancelTrial_success() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(1));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);

        TrialBooking result = trialService.cancelTrial(9L, 2L);

        assertThat(result.getStatus()).isEqualTo(4);
        verify(parentNotifyService).notifyTrialToUser(eq(7L), any(TrialBooking.class), eq("CANCELLED"));
    }

    @Test
    @DisplayName("INC-158：同线索还有其它有效试听单时，取消其中一张不把线索退回跟进中")
    void cancelTrial_keepsLeadReservedWhenSiblingActive() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(1));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);
        // 该线索下另有 1 张 0-待确认 / 1-已确认 的试听单
        when(trialBookingMapper.selectCount(any())).thenReturn(1L);

        trialService.cancelTrial(9L, 2L);

        verify(leadInfoMapper, never()).update(eq(null), any());
    }

    @Test
    @DisplayName("INC-158：线索下已无有效试听单时，取消仍按 INC-118 退回 1-跟进中并补备注")
    void cancelTrial_revertsLeadWhenNoSibling() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(1));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);
        when(trialBookingMapper.selectCount(any())).thenReturn(0L);
        when(leadInfoMapper.update(eq(null), any())).thenReturn(1);

        trialService.cancelTrial(9L, 2L);

        // 第一次 CAS 2→1，第二次在 status=1 前提下追加备注
        verify(leadInfoMapper, org.mockito.Mockito.times(2)).update(eq(null), any());
    }

    // ==================== 家长 H5 ====================

    private User parent() {
        User u = new User();
        u.setId(7L);
        u.setPhone("13900000001");
        u.setRealName("刘女士");
        return u;
    }

    private ParentTrialRequest parentRequest() {
        ParentTrialRequest r = new ParentTrialRequest();
        r.setCourseId(1L);
        r.setStudentName("刘小小");
        r.setPreferredDate(LocalDate.of(2026, 12, 10));
        return r;
    }

    @Test
    @DisplayName("家长提交试听：同手机号无线索时自动新建（source=1 线上H5）+ booking 待确认")
    void parentCreateTrial_createsLead() {
        when(userMapper.selectById(7L)).thenReturn(parent());
        when(leadInfoMapper.selectOne(any())).thenReturn(null);
        doAnswer(inv -> {
            LeadInfo l = inv.getArgument(0);
            l.setId(20L);
            return 1;
        }).when(leadInfoMapper).insert(any(LeadInfo.class));
        when(trialBookingMapper.insert(any(TrialBooking.class))).thenReturn(1);

        TrialBooking result = trialService.parentCreateTrial(7L, parentRequest());

        org.mockito.ArgumentCaptor<LeadInfo> captor =
                org.mockito.ArgumentCaptor.forClass(LeadInfo.class);
        verify(leadInfoMapper).insert(captor.capture());
        assertThat(captor.getValue().getSourceChannel()).isEqualTo(1);
        assertThat(captor.getValue().getStatus()).isEqualTo(0);
        assertThat(result.getParentUserId()).isEqualTo(7L);
        assertThat(result.getStatus()).isEqualTo(0);
        assertThat(result.getLeadId()).isEqualTo(20L);
    }

    @Test
    @DisplayName("家长提交试听：同手机号同姓名的在跟进线索则复用，不重复建线索")
    void parentCreateTrial_reusesLeadByPhone() {
        when(userMapper.selectById(7L)).thenReturn(parent());
        LeadInfo existing = lead(1);
        existing.setId(20L);
        // INC-26：改为「手机号 + 学员姓名 + 在跟进状态」查列表
        when(leadInfoMapper.selectList(any())).thenReturn(java.util.List.of(existing));
        when(trialBookingMapper.insert(any(TrialBooking.class))).thenReturn(1);

        TrialBooking result = trialService.parentCreateTrial(7L, parentRequest());

        verify(leadInfoMapper, never()).insert(any(LeadInfo.class));
        assertThat(result.getLeadId()).isEqualTo(20L);
    }

    @Test
    @DisplayName("家长取消他人预约：403")
    void parentCancelTrial_forbidden() {
        TrialBooking others = booking(0);
        others.setParentUserId(7L);
        when(trialBookingMapper.selectById(9L)).thenReturn(others);

        assertThatThrownBy(() -> trialService.parentCancelTrial(99L, 9L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无权操作");
    }

    @Test
    @DisplayName("家长取消自己的待确认预约：成功并通知")
    void parentCancelTrial_success() {
        when(trialBookingMapper.selectById(9L)).thenReturn(booking(0));
        when(trialBookingMapper.update(any(), any())).thenReturn(1);

        TrialBooking result = trialService.parentCancelTrial(7L, 9L);

        assertThat(result.getStatus()).isEqualTo(4);
        verify(parentNotifyService).notifyTrialToUser(eq(7L), any(TrialBooking.class), eq("CANCELLED"));
    }

    // ==================== 漏斗口径 ====================

    @Test
    @DisplayName("漏斗口径：阶段累计计数（已约=2/3/4，已到店=3/4，转化=4）与渠道分布")
    void leadFunnel_ratiosAndDistribution() {
        StatisticsServiceImpl statistics = new StatisticsServiceImpl(
                null, null, null, null, null, null, null, null,
                null, null, null, null, leadInfoMapper);
        // selectCount 连续返回：total=5, booked=3, visited=2, converted=1
        when(leadInfoMapper.selectCount(any())).thenReturn(5L, 3L, 2L, 1L);
        Map<String, Object> row = new HashMap<>();
        row.put("source_channel", 1);
        row.put("cnt", 2L);
        when(leadInfoMapper.selectMaps(any())).thenReturn(List.of(row));

        Map<String, Object> funnel = statistics.getLeadFunnel();

        assertThat(funnel.get("totalLeads")).isEqualTo(5L);
        assertThat(funnel.get("bookedTrials")).isEqualTo(3L);
        assertThat(funnel.get("visitedTrials")).isEqualTo(2L);
        assertThat(funnel.get("converted")).isEqualTo(1L);
        // 预约率 3/5=0.6；到店率 2/3≈0.67；总转化率 1/5=0.2
        assertThat(((Number) funnel.get("bookingRate")).doubleValue()).isEqualTo(0.6);
        assertThat(((Number) funnel.get("visitRate")).doubleValue()).isEqualTo(0.67);
        assertThat(((Number) funnel.get("conversionRate")).doubleValue()).isEqualTo(0.2);
        @SuppressWarnings("unchecked")
        Map<String, Object> dist = (Map<String, Object>) funnel.get("sourceDistribution");
        assertThat(dist.get("onlineH5")).isEqualTo(2L);
    }
}
