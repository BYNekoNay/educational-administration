package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.auth.controller.AuthController;
import com.pzhu.eduadmin.modules.finance.service.FinanceReportService;
import com.pzhu.eduadmin.modules.statistics.controller.ExportController;
import com.pzhu.eduadmin.modules.statistics.service.ExportService;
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

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 导出端点权限回归：用真实 {@link JwtInterceptor} + standalone MockMvc 验证
 * 越权角色被拒绝（真实 HTTP 403），授权角色放行（200）。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("导出端点权限：越权 403 / 授权 200")
class ExportPermissionTest {

    @Mock private UserMapper userMapper;
    @Mock private RoleService roleService;
    @Mock private ExportService exportService;

    private JwtUtil jwtUtil;
    private MockMvc mockMvc;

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

        mockMvc = MockMvcBuilders
                .standaloneSetup(new ExportController(exportService, mock(FinanceReportService.class)))
                .addInterceptors(interceptor)
                .build();
    }

    @Test
    @DisplayName("教师角色导出学员 — HTTP 403")
    void teacherCannotExportStudents() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(2L, "TEACHER"));
        mockMvc.perform(get("/api/export/students")
                        .header("Authorization", bearer(2L, "TEACHER")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("财务角色导出学员 — HTTP 403")
    void financeCannotExportStudents() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        mockMvc.perform(get("/api/export/students")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("教务导出学员（具备 menu:student）— HTTP 200")
    void eduAdminCanExportStudents() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(3L, "EDU_ADMIN"));
        when(roleService.getRolePermissions("EDU_ADMIN")).thenReturn(List.of("menu:student"));
        mockMvc.perform(get("/api/export/students")
                        .header("Authorization", bearer(3L, "EDU_ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("财务导出风险名单（含学员姓名/剩余课时/风险等级）— HTTP 403")
    void financeCannotExportRiskStudents() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        mockMvc.perform(get("/api/export/risk-students")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("教务导出风险名单（具备 menu:dashboard）— HTTP 200")
    void eduAdminCanExportRiskStudents() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(3L, "EDU_ADMIN"));
        when(roleService.getRolePermissions("EDU_ADMIN")).thenReturn(List.of("menu:dashboard"));
        mockMvc.perform(get("/api/export/risk-students")
                        .header("Authorization", bearer(3L, "EDU_ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("财务导出退费列表（与退费列表同角色）— HTTP 200")
    void financeCanExportRefunds() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(4L, "FINANCE"));
        mockMvc.perform(get("/api/export/refunds")
                        .header("Authorization", bearer(4L, "FINANCE")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("教务导出退费列表（非退费列表角色）— HTTP 403")
    void eduAdminCannotExportRefunds() throws Exception {
        when(userMapper.selectOne(any())).thenReturn(user(3L, "EDU_ADMIN"));
        mockMvc.perform(get("/api/export/refunds")
                        .header("Authorization", bearer(3L, "EDU_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("下载票据白名单包含 5 个新端点且角色集合与列表一致")
    @SuppressWarnings("unchecked")
    void downloadEndpointWhitelistMatchesListRoles() throws Exception {
        Field field = AuthController.class.getDeclaredField("DOWNLOAD_ENDPOINTS");
        field.setAccessible(true);
        Map<String, Set<String>> endpoints = (Map<String, Set<String>>) field.get(null);

        assertThat(endpoints).containsEntry("/api/export/students", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
        assertThat(endpoints).containsEntry("/api/export/schedules", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
        assertThat(endpoints).containsEntry("/api/export/enrollments", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
        assertThat(endpoints).containsEntry("/api/export/refunds", Set.of("SUPER_ADMIN", "FINANCE", "ADMIN"));
        assertThat(endpoints).containsEntry("/api/export/exams", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
        assertThat(endpoints).containsEntry("/api/export/classes", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
        // 风险名单仅超管/教务可下载：下载票据白名单必须与 @RequireRole 一致，不能给财务留后门
        assertThat(endpoints).containsEntry("/api/export/risk-students", Set.of("SUPER_ADMIN", "EDU_ADMIN", "ADMIN"));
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
