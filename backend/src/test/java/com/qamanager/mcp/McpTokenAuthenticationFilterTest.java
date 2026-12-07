package com.qamanager.mcp;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.member.AccountRole;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class McpTokenAuthenticationFilterTest {

    private static final String METADATA =
            "resource_metadata=\"http://localhost:8080/.well-known/oauth-protected-resource/api/mcp\"";
    private static final String VALID = "qam_at_valid";

    private final McpConnectionService service = mock(McpConnectionService.class);
    private final McpTokenAuthenticationFilter filter = new McpTokenAuthenticationFilter(service,
            new McpProperties(true, "http://localhost:8080/", "http://localhost:3000", List.of("claude.ai"), 30, 90));
    private final AuthPrincipal principal =
            new AuthPrincipal(7L, "user", "hash", "User", AccountRole.MEMBER, false);
    private final McpAuth auth = new McpAuth(principal, 11L, Set.of("qa:read"));

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        when(service.authenticate(anyString())).thenReturn(Optional.empty());
        when(service.authenticate(VALID)).thenReturn(Optional.of(auth));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static MockHttpServletRequest request(String method, String path, String authorization) {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(path);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    @Test
    void 토큰이_없으면_401_과_WWW_Authenticate_에_resource_metadata_주소() throws Exception {
        for (String header : new String[] {null, "", "Basic dXNlcjpwYXNz", "Bearer "}) {
            var request = request("POST", "/api/mcp", header);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            assertThat(response.getStatus()).as(String.valueOf(header)).isEqualTo(401);
            assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Bearer " + METADATA);
            verify(chain, never()).doFilter(any(), any());
        }
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 토큰이_무효면_401_과_error_invalid_token() throws Exception {
        var request = request("POST", "/api/mcp", "Bearer qam_at_unknown");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate"))
                .isEqualTo("Bearer " + METADATA + ", error=\"invalid_token\"");
        verify(chain, never()).doFilter(any(), any());
        assertThat(request.getAttribute(McpTokenAuthenticationFilter.ATTR)).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 유효하면_SecurityContext_에_AuthPrincipal_이_서고_mcp_auth_속성이_붙는다() throws Exception {
        for (String method : List.of("POST", "GET", "DELETE")) {
            SecurityContextHolder.clearContext();
            var request = request(method, "/api/mcp", "Bearer " + VALID);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
            assertThat(response.getStatus()).isEqualTo(200);
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            assertThat(authentication).isNotNull();
            assertThat(authentication.isAuthenticated()).isTrue();
            assertThat(authentication.getPrincipal()).isSameAs(principal);
            assertThat(request.getAttribute(McpTokenAuthenticationFilter.ATTR)).isSameAs(auth);
        }
        assertThat(McpTokenAuthenticationFilter.ATTR).isEqualTo("mcp.auth");
    }

    @Test
    void api_mcp_가_아닌_경로에서는_동작하지_않는다() throws Exception {
        for (String path : List.of("/api/mcp/connections", "/api/mcp/info", "/api/qa", "/api/mcp/")) {
            var request = request("GET", path, "Bearer " + VALID);
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
            assertThat(response.getStatus()).as(path).isEqualTo(200);
            assertThat(request.getAttribute(McpTokenAuthenticationFilter.ATTR)).isNull();
        }
        assertThat(SecurityContextHolder.getContext().getAuthentication())
                .as("OAuth 토큰으로 다른 API 를 쓸 수 없다").isNull();
        verify(service, never()).authenticate(anyString());
    }

    @Test
    void 퍼센트_인코딩된_api_mcp_도_디코드된_경로로_판정한다() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/%6dcp");
        request.setServletPath("/api/mcp");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        verify(chain, never()).doFilter(any(), any());
    }

    @Test
    void CORS_사전_요청은_토큰_없이_통과() throws Exception {
        var request = request("OPTIONS", "/api/mcp", null);
        request.addHeader("Origin", "https://claude.ai");
        request.addHeader("Access-Control-Request-Method", "POST");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void 기존_JWT_로는_api_mcp_를_쓸_수_없다() throws Exception {
        var request = request("POST", "/api/mcp", "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiI3In0.sig");
        var response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).contains("error=\"invalid_token\"");
        verify(chain, never()).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
