package com.qamanager.audit;

import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.mcp.tools.McpServerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RequestLoggingFilterTest {

    private ApiRequestLogService logService;
    private RequestLoggingFilter filter;

    @BeforeEach
    void setUp() {
        logService = mock(ApiRequestLogService.class);
        ClientIpResolver ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn("1.2.3.4");
        filter = new RequestLoggingFilter(logService, ipResolver);
    }

    /** 컨테이너처럼 requestURI(원문)와 servletPath(디코드된 값)를 따로 둔다. */
    private static MockHttpServletRequest request(String method, String requestUri, String servletPath, String query) {
        MockHttpServletRequest req = new MockHttpServletRequest(method, requestUri);
        req.setServletPath(servletPath);
        req.setQueryString(query);
        return req;
    }

    private void run(MockHttpServletRequest req) throws Exception {
        filter.doFilter(req, new MockHttpServletResponse(), new MockFilterChain());
    }

    @Test
    void OAuth_경로의_쿼리스트링은_기록하지_않는다() throws Exception {
        run(request("POST", "/api/oauth/token", "/api/oauth/token", "refresh_token=qam_rt_secret"));

        verify(logService).record(eq("POST"), eq("/api/oauth/token"), isNull(), anyInt(), isNull(), isNull(),
                anyString(), any(), anyInt(), isNull());
    }

    @Test
    void 퍼센트_인코딩된_OAuth_경로도_디코드된_경로로_판정해_쿼리스트링을_기록하지_않는다() throws Exception {
        run(request("POST", "/api/%6Fauth/revoke", "/api/oauth/revoke", "token=qam_at_secret"));

        verify(logService).record(eq("POST"), anyString(), isNull(), anyInt(), isNull(), isNull(),
                anyString(), any(), anyInt(), isNull());
    }

    @Test
    void 인가_요청_id_는_경로에서도_가려서_기록한다() throws Exception {
        run(request("POST", "/api/oauth/authorize/pending/secret-request-id", "/api/oauth/authorize/pending/secret-request-id",
                "request=secret-request-id"));
        run(request("PUT", "/api/%6Fauth/authorize/pending/secret-request-id",
                "/api/oauth/authorize/pending/secret-request-id", null));

        verify(logService, org.mockito.Mockito.times(2)).record(anyString(), eq("/api/oauth/authorize/pending/{id}"),
                isNull(), anyInt(), isNull(), isNull(), anyString(), any(), anyInt(), isNull());
    }

    @Test
    void 인가_요청_조회_GET_은_기록하지_않는다() throws Exception {
        run(request("GET", "/api/oauth/authorize/pending/secret-request-id", "/api/oauth/authorize/pending/secret-request-id", null));

        verify(logService, never()).record(any(), any(), any(), anyInt(), any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void 다른_경로의_쿼리스트링은_그대로_기록한다() throws Exception {
        run(request("POST", "/api/qa", "/api/qa", "page=1"));

        verify(logService).record(eq("POST"), eq("/api/qa"), eq("page=1"), anyInt(), isNull(), isNull(),
                anyString(), any(), anyInt(), isNull());
    }

    @Test
    void MCP_tools_call_은_도구_이름만_쿼리스트링_자리에_기록한다() throws Exception {
        MockHttpServletRequest req = request("POST", "/api/mcp", "/api/mcp", "secret=1");
        req.addHeader("Authorization", "Bearer qam_at_secret");
        req.setContent("{\"method\":\"tools/call\",\"params\":{\"name\":\"get_qa\",\"arguments\":{\"qaId\":5}}}"
                .getBytes(StandardCharsets.UTF_8));

        filter.doFilter(req, new MockHttpServletResponse(),
                (request, response) -> request.setAttribute(McpServerConfig.TOOL_ATTR, "get_qa"));

        verify(logService).record(eq("POST"), eq("/api/mcp"), eq("tool=get_qa"), anyInt(), isNull(), isNull(),
                anyString(), any(), anyInt(), isNull());
    }

    @Test
    void 퍼센트_인코딩된_MCP_경로도_도구_이름만_기록한다() throws Exception {
        MockHttpServletRequest req = request("POST", "/api/%6Dcp", "/api/mcp", "secret=1");

        filter.doFilter(req, new MockHttpServletResponse(),
                (request, response) -> request.setAttribute(McpServerConfig.TOOL_ATTR, "search_qa"));

        verify(logService).record(eq("POST"), anyString(), eq("tool=search_qa"), anyInt(), isNull(), isNull(),
                anyString(), any(), anyInt(), isNull());
    }

    @Test
    void MCP_의_tools_call_이_아닌_요청은_기록하지_않는다() throws Exception {
        run(request("POST", "/api/mcp", "/api/mcp", null));

        verify(logService, never()).record(any(), any(), any(), anyInt(), any(), any(), any(), any(), anyInt(), any());
    }
}
