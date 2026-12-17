package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.security.DownloadTicketService;
import com.pzhu.eduadmin.security.StreamTicketService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 一次性票据绑定 User.version：登出/改密/禁用后未使用票据立即失效。 */
@ExtendWith(MockitoExtension.class)
@DisplayName("SSE / 导出票据会话版本校验")
class SessionTicketServiceTest {

    @Mock private UserMapper userMapper;

    private StreamTicketService streamTicketService;
    private DownloadTicketService downloadTicketService;

    @BeforeEach
    void setUp() {
        streamTicketService = new StreamTicketService();
        downloadTicketService = new DownloadTicketService();
        ReflectionTestUtils.setField(streamTicketService, "userMapper", userMapper);
        ReflectionTestUtils.setField(downloadTicketService, "userMapper", userMapper);
    }

    private User user(int version, int status) {
        User u = new User();
        u.setId(42L);
        u.setVersion(version);
        u.setStatus(status);
        return u;
    }

    @Test
    @DisplayName("SSE 票据：签发时记录 version，版本变化或禁用后消费返回 null")
    void streamTicketRejectedAfterVersionBump() {
        when(userMapper.selectOne(any(LambdaQueryWrapper.class)))
                .thenReturn(user(5, 1), user(6, 1));
        String revoked = streamTicketService.issue(42L);
        assertThat(streamTicketService.consume(revoked)).isNull();

        when(userMapper.selectOne(any(LambdaQueryWrapper.class)))
                .thenReturn(user(5, 1), user(5, 1), user(5, 1), user(5, 0));
        String valid = streamTicketService.issue(42L);
        assertThat(streamTicketService.consume(valid)).isEqualTo(42L);

        String disabled = streamTicketService.issue(42L);
        assertThat(streamTicketService.consume(disabled)).isNull();
    }

    @Test
    @DisplayName("导出票据：版本变化或端点不匹配时消费返回 null，正常票据一次即焚")
    void downloadTicketRejectedAfterVersionBump() {
        String endpoint = "/api/export/payments";
        when(userMapper.selectOne(any(LambdaQueryWrapper.class)))
                .thenReturn(user(3, 1), user(4, 1));
        String revoked = downloadTicketService.issue(42L, endpoint);
        assertThat(downloadTicketService.consume(revoked, endpoint)).isNull();

        when(userMapper.selectOne(any(LambdaQueryWrapper.class)))
                .thenReturn(user(3, 1), user(3, 1), user(3, 1), user(3, 1));
        String valid = downloadTicketService.issue(42L, endpoint);
        assertThat(downloadTicketService.consume(valid, endpoint)).isEqualTo(42L);
        assertThat(downloadTicketService.consume(valid, endpoint)).isNull();

        String wrongEndpoint = downloadTicketService.issue(42L, endpoint);
        assertThat(downloadTicketService.consume(wrongEndpoint, "/api/export/salaries")).isNull();
    }
}