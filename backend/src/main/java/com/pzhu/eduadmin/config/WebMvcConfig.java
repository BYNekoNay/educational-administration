package com.pzhu.eduadmin.config;

import com.pzhu.eduadmin.security.JwtInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Autowired
    private JwtInterceptor jwtInterceptor;

    @Value("${app.cors.allowed-origins:http://localhost:*,http://127.0.0.1:*}")
    private String[] allowedOrigins;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/api/**")
                // notifications/stream 走一次性票据（StreamTicketService），EventSource 无法带
                // Authorization 头，因此必须放行拦截器，由 Controller 自己校验 ticket
                .excludePathPatterns("/api/auth/login", "/api/auth/register", "/api/notifications/stream",
                        // 课表分享：免登录只读访问，Controller 内部校验有效期/状态并限频
                        "/api/public/schedule-shares/**",
                        // 证书真伪校验：仅放行该具体路径，返回脱敏信息；其余 /api/public/** 仍需登录
                        "/api/public/certificates/verify");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns(allowedOrigins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
