package com.pzhu.eduadmin.integration;

import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 回正动作的接口级越权测试：真实 JWT + 拦截器 + 控制器角色注解。
 * 每个动作选取一个不该有权限的角色，断言 403（而非 404/500/静默成功）。
 */
@AutoConfigureMockMvc
@DisplayName("回正动作接口越权测试")
class ReversalPermissionIntegrationTest extends IntegrationTestSupport {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtUtil jwtUtil;

    private Long eduId;
    private Long financeId;
    private Long teacherId;

    @BeforeEach
    void setUpUsers() {
        eduId = givenUser("perm-edu", "EDU_ADMIN");
        financeId = givenUser("perm-finance", "FINANCE");
        teacherId = givenUser("perm-teacher", "TEACHER");
    }

    @Test
    @DisplayName("A1 收费作废：教务无权限 — 403")
    void eduCannotVoidPayment() throws Exception {
        mockMvc.perform(post("/api/finance/payments/999999/void")
                        .header("Authorization", bearer(eduId, "EDU_ADMIN"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A2 撤销请假审批：教师走教务接口 — 403")
    void teacherCannotUseEduLeaveRevoke() throws Exception {
        mockMvc.perform(put("/api/edu/leave-requests/999999/revoke")
                        .header("Authorization", bearer(teacherId, "TEACHER"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A3 撤销结课：财务无权限 — 403")
    void financeCannotUncompleteLesson() throws Exception {
        mockMvc.perform(post("/api/edu/schedules/999999/uncomplete")
                        .header("Authorization", bearer(financeId, "FINANCE"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A8 撤销离职：教师无权限 — 403")
    void teacherCannotRestoreResignation() throws Exception {
        mockMvc.perform(put("/api/edu/teachers/999999/resign/restore")
                        .header("Authorization", bearer(teacherId, "TEACHER"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A9 撤销发证：财务无权限 — 403")
    void financeCannotRevokeCertificate() throws Exception {
        mockMvc.perform(post("/api/edu/exams/signups/999999/certificate/revoke")
                        .header("Authorization", bearer(financeId, "FINANCE"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A10 撤销补课完成：财务无权限 — 403")
    void financeCannotRevokeMakeup() throws Exception {
        mockMvc.perform(put("/api/edu/makeups/999999/uncomplete")
                        .header("Authorization", bearer(financeId, "FINANCE"))
                        .contentType("application/json")
                        .content("{\"reason\":\"越权\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A5 家长撤回退费：教师无权限 — 403")
    void teacherCannotWithdrawRefund() throws Exception {
        mockMvc.perform(post("/api/parent/refunds/999999/withdraw")
                        .header("Authorization", bearer(teacherId, "TEACHER"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("A4 家长撤回请假：教师无权限 — 403")
    void teacherCannotWithdrawLeave() throws Exception {
        mockMvc.perform(post("/api/parent/leave-requests/999999/withdraw")
                        .header("Authorization", bearer(teacherId, "TEACHER"))
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    private Long givenUser(String username, String role) {
        User user = new User();
        user.setUsername(username + "-" + System.nanoTime());
        user.setPassword("integration-test-placeholder");
        user.setRealName(username);
        user.setRoleCode(role);
        user.setStatus(1);
        user.setVersion(0);
        userMapper.insert(user);
        return user.getId();
    }

    private String bearer(Long userId, String role) {
        return "Bearer " + jwtUtil.generateToken(userId, "perm-" + userId, role, 0);
    }
}
