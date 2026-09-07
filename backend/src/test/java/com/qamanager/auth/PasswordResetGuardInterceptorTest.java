package com.qamanager.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordResetGuardInterceptorTest {

    @Test
    void 비밀번호_변경에_필요한_경로만_허용한다() {
        assertThat(PasswordResetGuardInterceptor.isAllowed("GET", "/api/me")).isTrue();
        assertThat(PasswordResetGuardInterceptor.isAllowed("POST", "/api/me/password")).isTrue();
        assertThat(PasswordResetGuardInterceptor.isAllowed("POST", "/api/auth/logout")).isTrue();
        assertThat(PasswordResetGuardInterceptor.isAllowed("POST", "/api/auth/refresh")).isTrue();
        assertThat(PasswordResetGuardInterceptor.isAllowed("OPTIONS", "/api/projects")).isTrue();
    }

    @Test
    void 그_외_데이터_API_는_막는다() {
        assertThat(PasswordResetGuardInterceptor.isAllowed("PATCH", "/api/me")).isFalse();
        assertThat(PasswordResetGuardInterceptor.isAllowed("GET", "/api/projects")).isFalse();
        assertThat(PasswordResetGuardInterceptor.isAllowed("GET", "/api/members")).isFalse();
        assertThat(PasswordResetGuardInterceptor.isAllowed("POST", "/api/files/presigned")).isFalse();
        assertThat(PasswordResetGuardInterceptor.isAllowed("GET", "/api/notifications/stream")).isFalse();
        assertThat(PasswordResetGuardInterceptor.isAllowed("GET", "/api/me/notification-settings")).isFalse();
    }
}
