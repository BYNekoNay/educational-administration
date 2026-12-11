package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pzhu.eduadmin.modules.attendance.controller.TeacherAttendanceController;
import com.pzhu.eduadmin.modules.attendance.service.AttendanceService;
import com.pzhu.eduadmin.modules.attendance.service.LeaveRequestService;
import com.pzhu.eduadmin.modules.notification.service.ParentNotifyService;
import com.pzhu.eduadmin.modules.schedule.entity.ScheduleLesson;
import com.pzhu.eduadmin.modules.schedule.service.LessonCompletionService;
import com.pzhu.eduadmin.modules.schedule.service.ScheduleService;
import com.pzhu.eduadmin.modules.statistics.controller.StatisticsController;
import com.pzhu.eduadmin.modules.statistics.service.DashboardTodoService;
import com.pzhu.eduadmin.modules.statistics.service.StatisticsService;
import com.pzhu.eduadmin.modules.student.service.MakeupService;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.RoleService;
import com.pzhu.eduadmin.security.DownloadTicketService;
import com.pzhu.eduadmin.security.JwtInterceptor;
import com.pzhu.eduadmin.security.JwtUtil;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 权限收紧回归：
 * <ul>
 *   <li>统计接口按最小必要收敛：招生/到课/课时消耗不再对财务开放；财务看板依赖的
 *       学员流失率、班级活跃度保留。</li>
 *   <li>/api/teacher/lessons 与 /today-lessons 只允许教师本人调用，管理员不再拿到
 *       恒空的“我的课次”。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("权限收紧：统计接口与教师我的课次")
class PermissionTighteningTest {

    @Mock private UserMapper userMapper;
    @Mock private RoleService roleService;
    @Mock private StatisticsService statisticsService;
    @Mock private DashboardTodoService dashboardTodoService;
    @Mock private AttendanceService attendanceService;

    private JwtUtil jwtUtil;
    private MockMvc statisticsMvc;
    private MockMvc teacherMvc;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(cfg, ""), User.class);
    }

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", "test-secret-key-must-be-at-least-32-byte!!");
        ReflectionTestUtils.setField(jwtUtil, "expireMinutes", 60L);

        JwtInterceptor interceptor = new JwtInterceptor();
        ReflectionTestUtils.setField(interceptor, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(interceptor, "userMapper", userMapper);
        ReflectionTestUtils.setField(interceptor, "downloadTicketService", new DownloadTicketService());
        ReflectionTestUtils.setField(interceptor, "roleService", roleService);

        statisticsMvc = MockMvcBuilders
                .standaloneSetup(new StatisticsController(statisticsService, dashboardTodoService))
                .addInterceptors(interceptor)
                .build();

        teacherMvc = MockMvcBuilders
                .standaloneSetup(new TeacherAttendanceController(
                        attendanceService,
                        mock(ScheduleService.class),
                        mock(LeaveRequestService.class),
                        mock(ParentNotifyService.class),
                        mock(MakeupService.class),
                        mock(LessonCompletionService.class)))
                .addInterceptors(interceptor)
                .build();
    }

    // ==================== 统计接口最小必要 ====================

    @Test
    @DisplayName("财务读取招生统计 — HTTP 403")
    void financeCannotReadEnrollmentStats() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        statisticsMvc.perform(get("/api/admin/statistics/enrollments")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("财务读取到课率 — HTTP 403")
    void financeCannotReadAttendanceRate() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        statisticsMvc.perform(get("/api/admin/statistics/attendance-rate")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("财务读取课时消耗 — HTTP 403")
    void financeCannotReadLessonConsumption() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        statisticsMvc.perform(get("/api/admin/statistics/lesson-consumption")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("财务读取学员流失率（看板页签依赖）— HTTP 200")
    void financeCanReadStudentLoss() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        when(statisticsService.getStudentLossTrend()).thenReturn(List.of());
        statisticsMvc.perform(get("/api/admin/statistics/student-loss")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("财务读取班级活跃度（看板页签依赖）— HTTP 200")
    void financeCanReadClassActivity() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        when(statisticsService.getClassActivity()).thenReturn(List.of());
        statisticsMvc.perform(get("/api/admin/statistics/class-activity")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("教务读取招生统计 — HTTP 200")
    void eduAdminCanReadEnrollmentStats() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(3L, "EDU_ADMIN"));
        when(statisticsService.getDashboard()).thenReturn(Map.<String, Object>of("cards", Map.of("activeStudents", 10)));
        statisticsMvc.perform(get("/api/admin/statistics/enrollments")
                        .header("Authorization", bearer(3L, "EDU_ADMIN")))
                .andExpect(status().isOk());
    }

    // ==================== 教师「我的课次」 ====================

    @Test
    @DisplayName("超管调用 /teacher/lessons — HTTP 403（不再静默返回空列表）")
    void superAdminCannotReadTeacherLessons() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(1L, "SUPER_ADMIN"));
        teacherMvc.perform(get("/api/teacher/lessons")
                        .header("Authorization", bearer(1L, "SUPER_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("教务调用 /teacher/today-lessons — HTTP 403")
    void eduAdminCannotReadTodayLessons() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(3L, "EDU_ADMIN"));
        teacherMvc.perform(get("/api/teacher/today-lessons")
                        .header("Authorization", bearer(3L, "EDU_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("教师调用 /teacher/lessons — HTTP 200")
    void teacherCanReadOwnLessons() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(2L, "TEACHER"));
        when(attendanceService.pageTeacherLessons(anyLong(), anyInt(), anyInt(), any(), any()))
                .thenReturn(new Page<ScheduleLesson>());
        teacherMvc.perform(get("/api/teacher/lessons")
                        .header("Authorization", bearer(2L, "TEACHER")))
                .andExpect(status().isOk());
    }

    private String bearer(Long userId, String role) {
        return "Bearer " + jwtUtil.generateToken(userId, "user-" + userId, role, 0);
    }

    private User user(Long id, String role) {
        User user = new User();
        user.setId(id);
        user.setUsername("user-" + id);
        user.setRoleCode(role);
        user.setStatus(1);
        user.setVersion(0);
        return user;
    }
}
