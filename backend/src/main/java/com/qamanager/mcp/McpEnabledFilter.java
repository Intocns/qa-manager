package com.qamanager.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * app.mcp.enabled=false 일 때 MCP / OAuth 경로를 404 로 막는 스위치. 보안 필터보다 먼저 실행된다.
 * 대상: /api/mcp (정확히), /api/oauth/**, /.well-known/oauth-*.
 * /api/mcp/info, /api/mcp/connections 등 프론트용 API 는 막지 않는다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class McpEnabledFilter extends OncePerRequestFilter {

    private final McpProperties properties;

    public McpEnabledFilter(McpProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!properties.enabled() && isMcpPath(decodedPath(request))) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }

    /** 컨테이너가 디코드·정규화한 경로(servletPath + pathInfo). 원본 URI 는 %6f 같은 인코딩으로 우회될 수 있다. */
    private static String decodedPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
    }

    private static boolean isMcpPath(String path) {
        return path.equals("/api/mcp")
                || path.startsWith("/api/oauth/")
                || path.startsWith("/.well-known/oauth-");
    }
}
