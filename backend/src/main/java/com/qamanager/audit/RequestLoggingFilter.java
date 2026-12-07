package com.qamanager.audit;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.RequestPaths;
import com.qamanager.mcp.tools.McpServerConfig;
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
 * /api/oauth/** 는 쿼리스트링을 기록하지 않는다(코드·토큰이 실릴 수 있음). 인가 요청 id 는 경로에서도 가린다.
 * /api/mcp 는 tools/call 만 기록하고, 쿼리스트링 자리에 도구 이름(tool=<name>)만 남긴다. 인자·헤더는 남기지 않는다.
 * 도구 이름은 본문을 다시 읽지 않고 MCP 엔드포인트가 요청 속성(McpServerConfig.TOOL_ATTR)에 남긴 값을 체인 뒤에 읽는다.
 *
 * filter 순서는 JwtAuthenticationFilter 보다 뒤 (Spring Security 가 인증 처리 후 SecurityContext 에 principal 이 채워진 상태에서 캡처).
 * 본 filter 는 SecurityFilterChain 이후로 동작하도록 일반 Component 로 등록 + @Order 후순위.
 */
@Component
@Order(Integer.MAX_VALUE - 100)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final String PENDING_PATH_PREFIX = "/api/oauth/authorize/pending/";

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
            if (!isMcpPath(request) || toolName(request) != null) { // MCP 는 tools/call 만 기록
                record(request, response, (int) (System.currentTimeMillis() - start), errorMessage);
            }
        }
    }

    private void record(HttpServletRequest request, HttpServletResponse response, int duration, String errorMessage) {
        Long memberId = null;
        String username = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
            memberId = p.id();
            username = p.username();
        }
        String queryString;
        if (isMcpPath(request)) {
            queryString = "tool=" + toolName(request);
        } else if (isOAuthPath(request)) {
            queryString = null;
        } else {
            queryString = request.getQueryString();
        }
        logService.record(
            request.getMethod(),
            loggedUri(request),
            queryString,
            response.getStatus(),
            memberId,
            username,
            clientIpResolver.resolve(request),
            request.getHeader("User-Agent"),
            duration,
            errorMessage
        );
    }

    /** MCP 엔드포인트가 tools/call 처리 중 남긴 도구 이름. 없으면 null. */
    private static String toolName(HttpServletRequest req) {
        return req.getAttribute(McpServerConfig.TOOL_ATTR) instanceof String name ? name : null;
    }

    /**
     * OAuth 경로는 쿼리스트링에 인가 코드·토큰·state 가 실릴 수 있어 기록하지 않는다.
     * 퍼센트 인코딩 우회를 막기 위해 컨테이너가 디코드한 경로(servletPath + pathInfo)로 판정한다.
     */
    private static boolean isOAuthPath(HttpServletRequest req) {
        String path = RequestPaths.decodedPath(req);
        return path.equals("/api/oauth") || path.startsWith("/api/oauth/");
    }

    /** MCP 엔드포인트(정확히 /api/mcp, 디코드된 경로 기준). */
    private static boolean isMcpPath(HttpServletRequest req) {
        return RequestPaths.decodedPath(req).equals("/api/mcp");
    }

    /**
     * 기록할 경로. 인가 요청 조회(/api/oauth/authorize/pending/{id})는 id 를 가린다 — 10분 동안 그 요청을 승인할 수 있는 값이다.
     * 지금은 GET 이라 기록 대상이 아니지만 기록 규칙이 바뀌어도 남지 않게 한다. 결정(decision)은 id 를 본문으로만 받는다.
     */
    private static String loggedUri(HttpServletRequest req) {
        if (RequestPaths.decodedPath(req).startsWith(PENDING_PATH_PREFIX)) {
            return PENDING_PATH_PREFIX + "{id}";
        }
        return req.getRequestURI();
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
