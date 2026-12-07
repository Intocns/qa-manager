package com.qamanager.auth;

import com.qamanager.member.TeamMemberRepository;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private final JwtTokenProvider tokenProvider = mock(JwtTokenProvider.class);
    private final AuthCookieUtil cookieUtil = mock(AuthCookieUtil.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(tokenProvider,
            mock(TeamMemberRepository.class), cookieUtil, mock(TokenBlacklistService.class));

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void api_mcp_에서는_JWT_헤더나_쿠키를_보지_않는다() throws Exception {
        when(cookieUtil.readAccessCookie(any())).thenReturn("eyJ.cookie.jwt");
        // 퍼센트 인코딩된 경로도 컨테이너가 디코드한 servletPath 로 판정한다
        for (String[] path : new String[][] {{"/api/mcp", "/api/mcp"}, {"/api/%6dcp", "/api/mcp"}}) {
            var request = new MockHttpServletRequest("POST", path[0]);
            request.setServletPath(path[1]);
            request.addHeader("Authorization", "Bearer eyJ.header.jwt");
            var response = new MockHttpServletResponse();
            FilterChain chain = mock(FilterChain.class);

            filter.doFilter(request, response, chain);

            verify(chain).doFilter(request, response);
        }
        verify(tokenProvider, never()).parse(anyString());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void api_mcp_하위_경로는_기존대로_JWT_를_본다() throws Exception {
        for (String path : new String[] {"/api/mcp/connections", "/api/mcp/info"}) {
            var request = new MockHttpServletRequest("GET", path);
            request.setServletPath(path);
            request.addHeader("Authorization", "Bearer eyJ.header.jwt");

            filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));
        }
        verify(tokenProvider, times(2)).parse("eyJ.header.jwt");
    }
}
