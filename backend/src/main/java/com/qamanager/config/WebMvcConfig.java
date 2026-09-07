package com.qamanager.config;

import com.qamanager.auth.PasswordResetGuardInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final PasswordResetGuardInterceptor passwordResetGuard;

    public WebMvcConfig(PasswordResetGuardInterceptor passwordResetGuard) {
        this.passwordResetGuard = passwordResetGuard;
    }

    @Override
    public void addInterceptors(@NonNull InterceptorRegistry registry) {
        // Security 필터 체인 이후(인증 완료 상태)에 동작한다. /api 밖(actuator 등)은 대상 아님.
        registry.addInterceptor(passwordResetGuard).addPathPatterns("/api/**");
    }
}
