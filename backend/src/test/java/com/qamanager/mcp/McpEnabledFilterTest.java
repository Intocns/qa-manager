package com.qamanager.mcp;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class McpEnabledFilterTest {

    private static McpEnabledFilter filter(boolean enabled) {
        return new McpEnabledFilter(new McpProperties(enabled, "http://localhost:8080", "http://localhost:3000",
                List.of("claude.ai"), 30, 90));
    }

    @Test
    void 비활성이면_MCP_OAuth_경로는_404() throws Exception {
        for (String path : List.of("/api/mcp", "/api/oauth/token", "/.well-known/oauth-authorization-server")) {
            var request = new MockHttpServletRequest("GET", path);
            request.setServletPath(path);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter(false).doFilter(request, response, chain);

            assertThat(response.getStatus()).as(path).isEqualTo(404);
            verify(chain, never()).doFilter(request, response);
        }
    }

    @Test
    void 비활성이어도_info_와_다른_API_는_통과() throws Exception {
        for (String path : List.of("/api/mcp/info", "/api/mcp/connections", "/api/qa")) {
            var request = new MockHttpServletRequest("GET", path);
            request.setServletPath(path);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter(false).doFilter(request, response, chain);

            assertThat(response.getStatus()).as(path).isEqualTo(200);
            verify(chain).doFilter(request, response);
        }
    }

    @Test
    void 비활성이면_퍼센트_인코딩으로_우회할_수_없다() throws Exception {
        // 컨테이너는 requestURI 는 원본 그대로 두고 servletPath 에 디코드된 경로를 준다.
        var cases = java.util.Map.of(
                "/api/oauth/t%6fken", "/api/oauth/token",
                "/.well-known/%6fauth-authorization-server", "/.well-known/oauth-authorization-server",
                "/api/%6dcp", "/api/mcp");
        for (var c : cases.entrySet()) {
            var request = new MockHttpServletRequest("GET", c.getKey());
            request.setServletPath(c.getValue());
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter(false).doFilter(request, response, chain);

            assertThat(response.getStatus()).as(c.getKey()).isEqualTo(404);
            verify(chain, never()).doFilter(request, response);
        }
    }

    @Test
    void 활성이면_모두_통과() throws Exception {
        for (String path : List.of("/api/mcp", "/api/oauth/token", "/.well-known/oauth-authorization-server")) {
            var request = new MockHttpServletRequest("GET", path);
            request.setServletPath(path);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter(true).doFilter(request, response, chain);

            assertThat(response.getStatus()).as(path).isEqualTo(200);
            verify(chain).doFilter(request, response);
        }
    }
}
