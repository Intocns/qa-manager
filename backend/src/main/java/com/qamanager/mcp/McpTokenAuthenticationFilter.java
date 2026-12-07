package com.qamanager.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * /api/mcp (정확히) 의 OAuth 액세스 토큰 인증. 다른 경로에서는 아무것도 하지 않는다.
 *
 * - 성공: 기존과 같은 AuthPrincipal 을 SecurityContext 에 세우고 요청 속성 {@link #ATTR} 에 {@link McpAuth} 를 둔다.
 * - 실패: 여기서 바로 401 + WWW-Authenticate(resource_metadata) 를 쓰고 체인을 멈춘다(RFC 9728 §5.1).
 * - 빈(@Component)으로 두지 않는다 — 서블릿 필터로 자동 등록되지 않고 Spring Security 체인 안에서만 돈다.
 * 토큰 원문은 로그에 남기지 않는다.
 */
public class McpTokenAuthenticationFilter extends OncePerRequestFilter {

    public static final String ATTR = "mcp.auth";
    public static final String MCP_PATH = "/api/mcp";

    private static final String BEARER = "bearer ";

    private final McpConnectionService connectionService;
    private final McpProperties properties;

    public McpTokenAuthenticationFilter(McpConnectionService connectionService, McpProperties properties) {
        this.connectionService = connectionService;
        this.properties = properties;
    }

    /** 컨테이너가 디코드·정규화한 경로(servletPath + pathInfo)가 정확히 /api/mcp 인지. */
    public static boolean isMcpEndpoint(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        return MCP_PATH.equals((servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo));
    }

    /** 401 + WWW-Authenticate. invalidToken 이면 error="invalid_token" 을 붙인다(RFC 6750 §3). */
    public static void writeUnauthorized(HttpServletResponse response, McpProperties properties,
                                         boolean invalidToken) {
        String challenge = "Bearer resource_metadata=\"" + properties.issuer()
                + "/.well-known/oauth-protected-resource" + MCP_PATH + "\"";
        if (invalidToken) {
            challenge += ", error=\"invalid_token\"";
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader("WWW-Authenticate", challenge);
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        // CORS 사전 요청은 토큰을 싣지 않는다 — CorsFilter 가 먼저 응답하지만 여기서도 막지 않는다.
        return !isMcpEndpoint(request) || CorsUtils.isPreFlightRequest(request);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String token = bearerToken(request);
        if (token == null) {
            writeUnauthorized(response, properties, false);
            return;
        }
        Optional<McpAuth> auth = connectionService.authenticate(token);
        if (auth.isEmpty()) {
            writeUnauthorized(response, properties, true);
            return;
        }
        McpAuth mcpAuth = auth.get();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(
                mcpAuth.principal(), null, mcpAuth.principal().getAuthorities()));
        SecurityContextHolder.setContext(context);
        request.setAttribute(ATTR, mcpAuth);
        chain.doFilter(request, response);
    }

    /** Authorization: Bearer <token> 의 토큰. 없거나 비었으면 null. (스킴 이름은 대소문자 무관) */
    private static String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header == null || header.length() < BEARER.length()
                || !header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return null;
        }
        String token = header.substring(BEARER.length()).trim();
        return token.isEmpty() ? null : token;
    }
}
