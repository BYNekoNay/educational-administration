package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 普通管理员（ADMIN）全站只读拦截测试。
 *
 * <p>覆盖三件事：</p>
 * <ol>
 *   <li>后台控制台 GET 全部放行（含 @RequireRole 仅为 SUPER/FINANCE 的薪资、操作日志）；</li>
 *   <li>任意写请求一律 403 且提示可读，不依赖各接口是否漏配注解；</li>
 *   <li>白名单（登出/改密/消息已读/导出票据）可用，家长专属接口不会被“只读可见”误放行。</li>
 * </ol>
 */
@AutoConfigureMockMvc
@DisplayName("普通管理员只读权限测试")
class ReadOnlyAdminIntegrationTest extends IntegrationTestSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;

    private Long adminId;
    private String bearer;

    @BeforeEach
    void setUpReadOnlyUser() {
        User user = new User();
        user.setUsername("readonly-" + System.nanoTime());
        user.setPassword("integration-test-placeholder");
        user.setRealName("只读管理员");
        user.setRoleCode("ADMIN");
        user.setStatus(1);
        user.setVersion(0);
        userMapper.insert(user);
        adminId = user.getId();
        bearer = "Bearer " + jwtUtil.generateToken(adminId, user.getUsername(), "ADMIN", 0);
    }

    @Test
    @DisplayName("只读账号可查看学员列表（GET 200）")
    void canReadStudentList() throws Exception {
        mockMvc.perform(get("/api/edu/students").header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("只读账号可查看薪资列表（原 @RequireRole 仅 SUPER/FINANCE）")
    void canReadSalaryList() throws Exception {
        mockMvc.perform(get("/api/finance/salaries").param("pageNum", "1").param("pageSize", "10")
                        .header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("只读账号可查看操作日志")
    void canReadOperationLogs() throws Exception {
        mockMvc.perform(get("/api/admin/operation-logs").param("pageNum", "1").param("pageSize", "10")
                        .header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("只读账号可导出（导出属只读）")
    void canExport() throws Exception {
        mockMvc.perform(get("/api/export/students").header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("导出直链票据可签发（白名单）")
    void canIssueDownloadTicket() throws Exception {
        mockMvc.perform(post("/api/auth/download-ticket")
                        .header("Authorization", bearer)
                        .contentType("application/json")
                        .content("{\"endpoint\":\"/api/export/students\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("新增学员被拒绝：403 + 只读提示")
    void rejectCreateStudent() throws Exception {
        mockMvc.perform(post("/api/edu/students")
                        .header("Authorization", bearer)
                        .contentType("application/json")
                        .content("{\"name\":\"只读越权\",\"status\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message", containsString("只读")));
    }

    @Test
    @DisplayName("作废收费被拒绝：403")
    void rejectVoidPayment() throws Exception {
        mockMvc.perform(post("/api/finance/payments/1/void")
                        .header("Authorization", bearer)
                        .contentType("application/json")
                        .content("{\"reason\":\"只读越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("删除用户被拒绝：403")
    void rejectDeleteUser() throws Exception {
        mockMvc.perform(delete("/api/admin/users/1").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("修改角色权限被拒绝：403")
    void rejectUpdateRolePermissions() throws Exception {
        mockMvc.perform(put("/api/admin/roles/code/EDU_ADMIN/permissions")
                        .header("Authorization", bearer)
                        .contentType("application/json")
                        .content("{\"permissionCodes\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("消息已读标记可用（白名单）")
    void allowNotificationReadAll() throws Exception {
        mockMvc.perform(put("/api/notifications/read-all").header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("修改自己密码可用（白名单，原密码错误返回 400 而非 403）")
    void allowChangeOwnPassword() throws Exception {
        mockMvc.perform(put("/api/auth/password")
                        .header("Authorization", bearer)
                        .contentType("application/json")
                        .content("{\"oldPassword\":\"wrong-pass\",\"newPassword\":\"abc12345\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("登出可用（白名单）")
    void allowLogout() throws Exception {
        mockMvc.perform(post("/api/auth/logout").header("Authorization", bearer))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("家长专属接口不会被只读放行：403")
    void rejectParentScopedApi() throws Exception {
        mockMvc.perform(get("/api/parent/students/1/makeups").header("Authorization", bearer))
                .andExpect(status().isForbidden());
    }
}
