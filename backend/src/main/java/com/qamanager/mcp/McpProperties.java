package com.qamanager.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * MCP 서버 / OAuth 설정. (app.mcp.*)
 *
 * - enabled=false 면 MCP·OAuth 엔드포인트는 404 ({@link McpEnabledFilter}).
 * - publicBaseUrl 은 외부에서 보이는 백엔드 주소(issuer), frontendBaseUrl 은 동의 화면이 있는 프론트 주소.
 */
@ConfigurationProperties("app.mcp")
public record McpProperties(boolean enabled, String publicBaseUrl, String frontendBaseUrl,
                            List<String> allowedRedirectHosts, int refreshIdleDays, int connectionMaxDays) {

    /** publicBaseUrl 에서 끝 슬래시를 뗀 값. */
    public String issuer() {
        return stripTrailingSlashes(publicBaseUrl);
    }

    public String resourceUrl() {
        return issuer() + "/api/mcp";
    }

    public String consentUrl(String requestId) {
        return stripTrailingSlashes(frontendBaseUrl) + "/oauth/consent?request=" + requestId;
    }

    private static String stripTrailingSlashes(String url) {
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }
}
