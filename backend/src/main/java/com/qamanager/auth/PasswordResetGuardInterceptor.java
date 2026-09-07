package com.qamanager.auth;

import com.qamanager.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 임시 비밀번호(관리자 초기화·초기 관리자 생성) 상태의 계정을 비밀번호 변경 외 API 에서 차단한다.
 *
 * 임시 비밀번호는 관리자가 전달하는 과정에서 노출될 수 있으므로, 본인이 새 비밀번호를 정하기 전에는
 * 그 자격으로 데이터에 접근할 수 없어야 한다. 허용 목록: 내 정보 조회(플래그 확인용), 비밀번호 변경, 로그아웃, 토큰 갱신.
 * 예외는 GlobalExceptionHandler 가 code=PASSWORD_CHANGE_REQUIRED 로 내려 프론트가 변경 화면으로 안내한다.
 */
@Component
public class PasswordResetGuardInterceptor implements HandlerInterceptor {

    public static final String ERROR_CODE = "PASSWORD_CHANGE_REQUIRED";

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthPrincipal p) || !p.passwordResetRequired()) {
            return true;
        }
        if (isAllowed(request.getMethod(), request.getRequestURI())) {
            return true;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, ERROR_CODE,
            "임시 비밀번호로 로그인한 상태입니다. 계속하려면 먼저 비밀번호를 변경하세요.");
    }

    static boolean isAllowed(String method, String path) {
        if ("OPTIONS".equalsIgnoreCase(method)) return true;
        return switch (path) {
            case "/api/me" -> "GET".equalsIgnoreCase(method);
            case "/api/me/password" -> "POST".equalsIgnoreCase(method);
            case "/api/auth/logout", "/api/auth/refresh" -> "POST".equalsIgnoreCase(method);
            default -> false;
        };
    }
}
