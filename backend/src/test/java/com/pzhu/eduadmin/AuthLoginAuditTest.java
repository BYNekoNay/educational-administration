package com.pzhu.eduadmin;

import com.pzhu.eduadmin.common.BusinessException;
import com.pzhu.eduadmin.common.Result;
import com.pzhu.eduadmin.modules.auth.controller.AuthController;
import com.pzhu.eduadmin.modules.auth.service.IAuthService;
import com.pzhu.eduadmin.modules.statistics.service.OperationLogService;
import com.pzhu.eduadmin.modules.user.dto.LoginRequest;
import com.pzhu.eduadmin.modules.user.dto.LoginResponse;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.security.DownloadTicketService;
import com.pzhu.eduadmin.security.StreamTicketService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * V27：登录成功/失败审计，不吞业务异常。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("登录审计")
class AuthLoginAuditTest {

    @Mock private IAuthService authService;
    @Mock private UserMapper userMapper;
    @Mock private StreamTicketService streamTicketService;
    @Mock private DownloadTicketService downloadTicketService;
    @Mock private OperationLogService operationLogService;

    private AuthController controller() {
        return new AuthController(authService, userMapper, streamTicketService,
                downloadTicketService, operationLogService);
    }

    private LoginRequest request(String username) {
        LoginRequest request = new LoginRequest();
        request.setUsername(username);
        request.setPassword("password123");
        return request;
    }

    @Test
    @DisplayName("登录成功：写用户 ID 与用户名快照")
    void login_success_writesAudit() {
        LoginResponse response = new LoginResponse("token", 9L, "teacher01",
                "张老师", "TEACHER", List.of());
        when(authService.login(any())).thenReturn(response);

        Result<LoginResponse> result = controller().login(request("teacher01"));

        assertThat(result.getData().getUserId()).isEqualTo(9L);
        verify(operationLogService).logAs(eq(9L), eq("teacher01"),
                eq("登录认证"), eq("用户登录成功"), eq("USER"), eq(9L));
    }

    @Test
    @DisplayName("登录失败：operatorId=0 + 尝试账号，并原样重抛")
    void login_failure_writesAuditAndRethrows() {
        when(authService.login(any())).thenThrow(new BusinessException("用户名或密码错误"));

        assertThatThrownBy(() -> controller().login(request("ghost")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("用户名或密码错误");

        verify(operationLogService).logAs(eq(0L), eq("ghost"),
                eq("登录认证"), any(String.class), eq("USER"), org.mockito.ArgumentMatchers.isNull());
    }
}
