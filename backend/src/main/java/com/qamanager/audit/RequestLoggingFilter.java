package com.qamanager.audit;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.auth.otp.ClientIpResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * API 요청 감사 로그 filter.
 *
 * 적재 대상:
 *  - 변경 요청 (POST/PUT/PATCH/DELETE)
 *  - /api/auth/* 경로의 모든 메서드 (로그인/리프레시/로그아웃)
 *
 * 제외:
 *  - /actuator/**, /swagger-ui/**, /v3/api-docs/**, /error
 *
 * /api/oauth/** 는 쿼리스트링을 기록하지 않는다(코드·토큰이 실릴 수 있음).
 *
 * filter 순서는 JwtAuthenticationFilter 보다 뒤 (Spring Security 가 인증 처리 후 SecurityContext 에 principal 이 채워진 상태에서 캡처).
 * 본 filter 는 SecurityFilterChain 이후로 동작하도록 일반 Component 로 등록 + @Order 후순위.
 */
@Component
@Order(Integer.MAX_VALUE - 100)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private final ApiRequestLogService logService;
    private final ClientIpResolver clientIpResolver;

    public RequestLoggingFilter(ApiRequestLogService logService, ClientIpResolver clientIpResolver) {
        this.logService = logService;
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        if (!shouldLog(request)) {
            chain.doFilter(request, response);
            return;
        }

        long start = System.currentTimeMillis();
        String errorMessage = null;
        try {
            chain.doFilter(request, response);
        } catch (RuntimeException | IOException | ServletException e) {
            errorMessage = e.getClass().getSimpleName() + ": " + e.getMessage();
            throw e;
        } finally {
            int duration = (int) (System.currentTimeMillis() - start);
            Long memberId = null;
            String username = null;
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
                memberId = p.id();
                username = p.username();
            }
            logService.record(
                request.getMethod(),
                request.getRequestURI(),
                isOAuthPath(request) ? null : request.getQueryString(),
                response.getStatus(),
                memberId,
                username,
                clientIpResolver.resolve(request),
                request.getHeader("User-Agent"),
                duration,
                errorMessage
            );
        }
    }

    /**
     * OAuth 경로는 쿼리스트링에 인가 코드·토큰·state 가 실릴 수 있어 기록하지 않는다.
     * 퍼센트 인코딩 우회를 막기 위해 컨테이너가 디코드한 경로(servletPath + pathInfo)로 판정한다.
     */
    private static boolean isOAuthPath(HttpServletRequest req) {
        String path = req.getServletPath() + (req.getPathInfo() == null ? "" : req.getPathInfo());
        return path.equals("/api/oauth") || path.startsWith("/api/oauth/");
    }

    private boolean shouldLog(HttpServletRequest req) {
        String path = req.getRequestURI();
        if (path == null) return false;
        if (path.startsWith("/actuator")
            || path.startsWith("/swagger-ui")
            || path.startsWith("/v3/api-docs")
            || path.equals("/error")
            || path.equals("/api/ping")
            || path.equals("/favicon.ico")) {
            return false;
        }
        String method = req.getMethod();
        if (path.startsWith("/api/auth/")) return true;
        return !"GET".equalsIgnoreCase(method)
            && !"OPTIONS".equalsIgnoreCase(method)
            && !"HEAD".equalsIgnoreCase(method);
    }
}
