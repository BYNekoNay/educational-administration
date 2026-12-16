package com.pzhu.eduadmin;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.pzhu.eduadmin.modules.user.entity.User;
import com.pzhu.eduadmin.modules.user.mapper.UserMapper;
import com.pzhu.eduadmin.modules.user.service.RoleService;
import com.pzhu.eduadmin.security.CurrentUserHolder;
import com.pzhu.eduadmin.security.JwtInterceptor;
import com.pzhu.eduadmin.security.JwtUtil;
import com.pzhu.eduadmin.security.RequirePermission;
import com.pzhu.eduadmin.security.RequireRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.impl.DefaultClaims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.method.HandlerMethod;

import java.io.PrintWriter;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("JWT 拦截器单元测试")
class JwtInterceptorTest {

    @Mock private JwtUtil jwtUtil;
    @Mock private UserMapper userMapper;
    @Mock private RoleService roleService;

    @InjectMocks
    private JwtInterceptor jwtInterceptor;

    @Mock private HttpServletRequest request;
    @Mock private HttpServletResponse response;
    @Mock private PrintWriter writer;
    @Mock private HandlerMethod handlerMethod;

    @BeforeAll
    static void initLambdaCache() {
        MybatisConfiguration cfg = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(cfg, ""), User.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        CurrentUserHolder.clear();
        lenient().when(response.getWriter()).thenReturn(writer);
        // HandlerMethod 在真实 Spring 中 beanType 恒非空；测试里统一桩成 Object，
        // 供 @RequireRole / @RequirePermission 的类级注解回退查找返回 null
        lenient().when(handlerMethod.getBeanType()).thenReturn((Class) Object.class);
    }

    @Test
    @DisplayName("handler 不是 HandlerMethod — 直接放行")
    void handlerNotHandlerMethod() throws Exception {
        boolean result = jwtInterceptor.preHandle(request, response, new Object());

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("无 Authorization header — 401")
    void noAuthHeader() throws Exception {
        when(request.getHeader("Authorization")).thenReturn(null);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
        verify(response).setStatus(401);
    }

    @Test
    @DisplayName("Authorization 不以 Bearer 开头 — 401")
    void invalidAuthHeader() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Basic xxx");

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("Token 过期 — 401")
    void expiredToken() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer expired.token.here");
        when(jwtUtil.parseToken(anyString())).thenThrow(new ExpiredJwtException(null, null, "expired"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("Token 解析异常 — 401")
    void invalidToken() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer invalid");
        when(jwtUtil.parseToken(anyString())).thenThrow(new RuntimeException("parse error"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("用户不存在 — 401")
    void userNotFound() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        when(userMapper.selectOne(any())).thenReturn(null);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("用户状态非 1 — 401")
    void userDisabled() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(0);
        when(userMapper.selectOne(any())).thenReturn(u);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("Token version 与 DB version 不一致 — 401 吊销检查")
    void versionMismatch() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setVersion(1); // DB version 更高
        u.setStatus(1);
        when(userMapper.selectOne(any())).thenReturn(u);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
    }

    @Test
    @DisplayName("正常通过无 RequireRole — 返回 true")
    void passNoRequireRole() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getBeanType()).thenReturn((Class) Object.class);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("RequireRole 角色匹配 — 通过")
    void requireRole_Match() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("SUPER_ADMIN");
        when(userMapper.selectOne(any())).thenReturn(u);

        // 模拟 @RequireRole({"SUPER_ADMIN"})
        when(handlerMethod.getMethodAnnotation(RequireRole.class))
                .thenReturn(createRequireRole("SUPER_ADMIN"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
    }

    @Test
    @DisplayName("RequireRole 角色不匹配 — 403")
    void requireRole_NoMatch() throws Exception {
        mockValidToken("1", "teacher", "TEACHER", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("TEACHER");
        when(userMapper.selectOne(any())).thenReturn(u);

        when(handlerMethod.getMethodAnnotation(RequireRole.class))
                .thenReturn(createRequireRole("SUPER_ADMIN"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
        verify(response).setStatus(403);
    }

    @Test
    @DisplayName("RequirePermission — SUPER_ADMIN 直接放行，不查权限码")
    void requirePermission_SuperAdminBypass() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("SUPER_ADMIN");
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getMethodAnnotation(RequirePermission.class))
                .thenReturn(createRequirePermission("menu:user"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
        verify(roleService, never()).getRolePermissions(anyString());
    }

    @Test
    @DisplayName("RequirePermission — 命中已授予权限码放行")
    void requirePermission_Granted() throws Exception {
        mockValidToken("2", "teacher1", "TEACHER", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("TEACHER");
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getMethodAnnotation(RequirePermission.class))
                .thenReturn(createRequirePermission("menu:student", "menu:course"));
        when(roleService.getRolePermissions("TEACHER")).thenReturn(List.of("menu:student"));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
        verify(roleService).getRolePermissions("TEACHER");
    }

    @Test
    @DisplayName("RequirePermission — 缺少权限码返回真实 HTTP 403 且不注入当前用户")
    void requirePermission_DeniedReturnsReal403() throws Exception {
        mockValidToken("4", "finance", "FINANCE", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("FINANCE");
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getMethodAnnotation(RequirePermission.class))
                .thenReturn(createRequirePermission("menu:user"));
        when(roleService.getRolePermissions("FINANCE")).thenReturn(List.of("menu:payment"));

        java.io.StringWriter sw = new java.io.StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(sw));

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isFalse();
        verify(response).setStatus(403);
        assertThat(sw.toString()).contains("\"code\":403").contains("权限不足");
        // 权限校验必须在 CurrentUserHolder.set() 之前完成，避免 ThreadLocal 泄漏
        assertThat(CurrentUserHolder.get()).isNull();
    }

    @Test
    @DisplayName("无 RequirePermission 注解 — 跳过权限码校验")
    void requirePermission_NoAnnotationSkip() throws Exception {
        mockValidToken("2", "teacher1", "TEACHER", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("TEACHER");
        when(userMapper.selectOne(any())).thenReturn(u);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
        verify(roleService, never()).getRolePermissions(anyString());
    }

    @Test
    @DisplayName("鉴权通过后 CurrentUserHolder 的 username 非空（审计操作人不再为 null）")
    void currentUserHolderCarriesUsername() throws Exception {
        mockValidToken("1", "admin", "SUPER_ADMIN", 0);
        User u = new User();
        u.setId(1L);
        u.setUsername("admin");
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("SUPER_ADMIN");
        when(userMapper.selectOne(any())).thenReturn(u);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);

        assertThat(result).isTrue();
        assertThat(CurrentUserHolder.get()).isNotNull();
        assertThat(CurrentUserHolder.get().getUsername()).isNotBlank().isEqualTo("admin");
    }

    @Test
    @DisplayName("afterCompletion 清除 CurrentUserHolder")
    void afterCompletion() throws Exception {
        jwtInterceptor.afterCompletion(request, response, handlerMethod, null);
        // 验证 CurrentUserHolder 已清除
        assertThat(com.pzhu.eduadmin.security.CurrentUserHolder.get()).isNull();
    }

    @Test
    @DisplayName("writeJson 输出格式正确的 JSON")
    void writeJsonOutputsValidJson() throws Exception {
        when(request.getHeader("Authorization")).thenReturn(null);

        java.io.StringWriter sw = new java.io.StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(sw));

        jwtInterceptor.preHandle(request, response, handlerMethod);

        String json = sw.toString();
        assertThat(json).startsWith("{");
        assertThat(json).endsWith("}");
        assertThat(json).contains("\"code\":401");
        assertThat(json).contains("\"data\":null");
    }

    @Test
    @DisplayName("writeJson 403 响应格式正确")
    void writeJson403Format() throws Exception {
        mockValidToken("1", "teacher", "TEACHER", 0);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        u.setRoleCode("TEACHER");
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getMethodAnnotation(RequireRole.class))
                .thenReturn(createRequireRole("SUPER_ADMIN"));

        java.io.StringWriter sw = new java.io.StringWriter();
        when(response.getWriter()).thenReturn(new PrintWriter(sw));

        jwtInterceptor.preHandle(request, response, handlerMethod);

        String json = sw.toString();
        assertThat(json).contains("\"code\":403");
        assertThat(json).contains("\"message\":\"无权访问该接口\"");
    }

    // 注：原先的 sseStreamAcceptsQueryToken 用例已删除。
    // /api/notifications/stream 现在在 WebMvcConfig 里 exclude，JwtInterceptor 根本不处理
    // 该请求（由 Controller 校验 60s 一次性票据），在拦截器层断言"是否接受 query token"已无意义。

    @Test
    @DisplayName("Authorization Header 优先于 query param token")
    void authHeaderOverridesQueryToken() throws Exception {
        when(request.getHeader("Authorization")).thenReturn("Bearer header.token");
        DefaultClaims claims = new DefaultClaims();
        claims.setSubject("1");
        claims.put("username", "admin");
        claims.put("roleCode", "SUPER_ADMIN");
        claims.put("version", 0);
        when(jwtUtil.parseToken("header.token")).thenReturn(claims);
        User u = new User();
        u.setVersion(0);
        u.setStatus(1);
        when(userMapper.selectOne(any())).thenReturn(u);
        when(handlerMethod.getBeanType()).thenReturn((Class) Object.class);

        boolean result = jwtInterceptor.preHandle(request, response, handlerMethod);
        assertThat(result).isTrue();
        verify(jwtUtil, never()).parseToken("query.token");
    }

    private void mockClaims(String userId, String username, String roleCode, int version) {
        DefaultClaims claims = new DefaultClaims();
        claims.setSubject(userId);
        claims.put("username", username);
        claims.put("roleCode", roleCode);
        claims.put("version", version);
        when(jwtUtil.parseToken("valid.token")).thenReturn(claims);
    }

    private void mockValidToken(String userId, String username, String roleCode, int version) {
        when(request.getHeader("Authorization")).thenReturn("Bearer valid.token");
        DefaultClaims claims = new DefaultClaims();
        claims.setSubject(userId);
        claims.put("username", username);
        claims.put("roleCode", roleCode);
        claims.put("version", version);
        when(jwtUtil.parseToken("valid.token")).thenReturn(claims);
    }

    private RequireRole createRequireRole(String... values) {
        return new RequireRole() {
            @Override public Class<? extends java.lang.annotation.Annotation> annotationType() { return RequireRole.class; }
            @Override public String[] value() { return values; }
        };
    }

    private RequirePermission createRequirePermission(String... values) {
        return new RequirePermission() {
            @Override public Class<? extends java.lang.annotation.Annotation> annotationType() { return RequirePermission.class; }
            @Override public String[] value() { return values; }
        };
    }
}
