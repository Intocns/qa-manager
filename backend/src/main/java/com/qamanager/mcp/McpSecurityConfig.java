package com.qamanager.mcp;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * MCP / OAuth 경로의 보안 설정 조각. {@code config.SecurityConfig} 의 단일 필터 체인에서 가져다 쓴다.
 */
public final class McpSecurityConfig {

    /** 인증 없이 열리는 OAuth 경로. /api/oauth/authorize/pending, /decision 은 로그인 쿠키가 필요하므로 포함하지 않는다. */
    public static final String[] PERMIT_ALL_PATHS = {
            "/.well-known/oauth-protected-resource",
            "/.well-known/oauth-protected-resource/**",
            "/.well-known/oauth-authorization-server",
            "/api/oauth/register",
            "/api/oauth/authorize",
            "/api/oauth/token",
            "/api/oauth/revoke",
    };

    /**
     * 브라우저 기반 MCP 클라이언트가 직접 부르는 경로. 모든 Origin 을 허용하되 쿠키(자격증명)는 허용하지 않는다(설계 §7).
     * /api/oauth/authorize 는 브라우저 이동(302)이라 CORS 대상이 아니다.
     */
    private static final List<String> PUBLIC_CORS_PATHS = List.of(
            "/.well-known/oauth-protected-resource",
            "/.well-known/oauth-protected-resource/**",
            "/.well-known/oauth-authorization-server",
            "/api/oauth/register",
            "/api/oauth/token",
            "/api/oauth/revoke",
            "/api/mcp");

    private McpSecurityConfig() {}

    /** 반드시 "/**" 보다 먼저 호출한다 — UrlBasedCorsConfigurationSource 는 먼저 등록된 패턴을 쓴다. */
    public static void registerCors(UrlBasedCorsConfigurationSource source) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOriginPatterns(List.of("*"));
        cfg.setAllowCredentials(false);
        cfg.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("*"));
        cfg.setExposedHeaders(List.of("WWW-Authenticate", "Mcp-Session-Id"));
        cfg.setMaxAge(3600L);
        PUBLIC_CORS_PATHS.forEach(path -> source.registerCorsConfiguration(path, cfg));
    }
}
