package com.qamanager.mcp.tools;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.mcp.McpAuth;
import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.McpTokenAuthenticationFilter;
import com.qamanager.member.AccountRole;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class McpServerConfigTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final McpProperties PROPERTIES = new McpProperties(true, "http://localhost:8080",
            "http://localhost:3000", List.of("claude.ai"), 30, 90);
    private static final AuthPrincipal PRINCIPAL =
            new AuthPrincipal(7L, "user", "hash", "User", AccountRole.MEMBER, false);

    private record EchoTool(String name, String scope) implements McpTool {
        @Override public String description() { return "에코"; }
        @Override public Map<String, Object> inputSchema() {
            return Map.of("type", "object", "properties", Map.of("text", Map.of("type", "string")));
        }
        @Override public Object call(McpToolArgs args, Long memberId) {
            return Map.of("text", args.requireString("text", 10), "memberId", memberId);
        }
    }

    private final McpToolRegistry registry = new McpToolRegistry(
            List.of(new EchoTool("echo", "qa:read"), new EchoTool("write_echo", "qa:write")), JSON);
    private final McpServerConfig.McpEndpointServlet servlet =
            new McpServerConfig.McpEndpointServlet(() -> McpServerConfig.createTransport(registry), PROPERTIES);

    private static MockHttpServletRequest post(String body, boolean authenticated) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/mcp");
        request.setServletPath("/api/mcp");
        request.setContentType("application/json");
        request.addHeader("Accept", "application/json, text/event-stream");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        if (authenticated) {
            request.setAttribute(McpTokenAuthenticationFilter.ATTR,
                    new McpAuth(PRINCIPAL, 11L, Set.of("qa:read")));
        }
        return request;
    }

    private MockHttpServletResponse send(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    private static JsonNode json(MockHttpServletResponse response) throws Exception {
        return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void 인증_속성이_없으면_401_이고_전송으로_넘기지_않는다() throws Exception {
        HttpServlet delegate = mock(HttpServlet.class);
        var guarded = new McpServerConfig.McpEndpointServlet(() -> delegate, PROPERTIES);
        MockHttpServletResponse response = new MockHttpServletResponse();

        guarded.service(post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}", false), response);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).startsWith("Bearer resource_metadata=");
        verify(delegate, never()).service(any(ServletRequest.class), any(ServletResponse.class));
    }

    @Test
    void initialize_는_지원하는_버전이면_그대로_아니면_최신으로_답한다() throws Exception {
        String init = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"%s\","
                + "\"capabilities\":{},\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}}";

        JsonNode known = json(send(post(init.formatted("2025-03-26"), true)));
        JsonNode unknown = json(send(post(init.formatted("1999-01-01"), true)));

        assertThat(known.at("/result/protocolVersion").asString()).isEqualTo("2025-03-26");
        assertThat(known.at("/result/serverInfo/name").asString()).isEqualTo("qa-manager");
        assertThat(known.at("/result/capabilities/tools").isObject()).isTrue();
        assertThat(unknown.at("/result/protocolVersion").asString()).isNotEqualTo("1999-01-01");
        assertThat(json(send(post(init.formatted("2025-06-18"), true))).at("/result/protocolVersion").asString())
                .isEqualTo("2025-06-18");
    }

    @Test
    void initialized_알림은_202() throws Exception {
        MockHttpServletResponse response =
                send(post("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}", true));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    void tools_list_는_도구_이름과_스키마를_돌려준다() throws Exception {
        JsonNode body = json(send(post("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}", true)));

        assertThat(body.at("/result/tools/0/name").asString()).isEqualTo("echo");
        assertThat(body.at("/result/tools/1/name").asString()).isEqualTo("write_echo");
        assertThat(body.at("/result/tools/0/inputSchema/type").asString()).isEqualTo("object");
    }

    @Test
    void tools_call_은_text_content_로_결과를_담고_도구_이름을_요청_속성에_남긴다() throws Exception {
        MockHttpServletRequest request = post("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"echo\",\"arguments\":{\"text\":\"hi\"}}}", true);

        JsonNode body = json(send(request));

        assertThat(body.at("/result/isError").asBoolean()).isFalse();
        assertThat(body.at("/result/content/0/type").asString()).isEqualTo("text");
        assertThat(JSON.readTree(body.at("/result/content/0/text").asString()))
                .isEqualTo(JSON.readTree("{\"text\":\"hi\",\"memberId\":7}"));
        assertThat(request.getAttribute(McpServerConfig.TOOL_ATTR)).isEqualTo("echo");
    }

    @Test
    void 도구_오류는_JSON_RPC_오류가_아니라_isError_결과() throws Exception {
        JsonNode scope = json(send(post("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"write_echo\",\"arguments\":{\"text\":\"hi\"}}}", true)));
        JsonNode invalid = json(send(post("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"echo\",\"arguments\":{}}}", true)));

        assertThat(scope.at("/result/isError").asBoolean()).isTrue();
        assertThat(scope.at("/result/content/0/text").asString()).contains("qa:write");
        assertThat(invalid.at("/result/isError").asBoolean()).isTrue();
        assertThat(invalid.at("/result/content/0/text").asString()).contains("text 은(는) 필수입니다.");
    }

    @Test
    void 모르는_메서드는_32601() throws Exception {
        JsonNode body = json(send(post("{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"resources/list\"}", true)));

        assertThat(body.at("/error/code").asInt()).isEqualTo(-32601);
    }

    @Test
    void 배치_배열은_32600() throws Exception {
        MockHttpServletResponse response =
                send(post("[{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}]", true));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(json(response).at("/error/code").asInt()).isEqualTo(-32600);
    }

    @Test
    void 전송_단계_오류는_JSON_RPC_형식이고_스택_트레이스를_싣지_않는다() throws Exception {
        MockHttpServletResponse malformed = send(post("{not json", true));
        MockHttpServletRequest wrongType = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", true);
        wrongType.setContentType("text/plain");
        MockHttpServletResponse unsupported = send(wrongType);

        JsonNode body = json(malformed);
        assertThat(malformed.getStatus()).isEqualTo(400);
        assertThat(body.at("/jsonrpc").asString()).isEqualTo("2.0");
        assertThat(body.at("/error/code").asInt()).isEqualTo(-32600);
        assertThat(body.has("stackTrace")).isFalse();
        assertThat(unsupported.getStatus()).isEqualTo(415);
        assertThat(unsupported.getContentAsString()).doesNotContain("stackTrace");
    }

    @Test
    void 본문이_1MB_를_넘으면_413() throws Exception {
        String big = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\",\"params\":{\"pad\":\""
                + "a".repeat(McpServerConfig.MAX_REQUEST_BYTES) + "\"}}";

        assertThat(send(post(big, true)).getStatus()).isEqualTo(413);
    }

    @Test
    void 처리_단계_내부_오류는_원본_예외_메시지를_싣지_않는다() throws Exception {
        MockHttpServletResponse response = send(post("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"echo\",\"arguments\":\"x\"}}", true));

        JsonNode body = json(response);
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(body.at("/error/code").asInt()).isEqualTo(-32603);
        assertThat(body.at("/error/message").asString()).isEqualTo("내부 오류가 발생했습니다.");
        assertThat(body.has("result")).isFalse();
        assertThat(body.at("/error").has("data")).isFalse();
        assertThat(response.getContentAsString()).doesNotContain("jackson", "Cannot", "io.modelcontextprotocol");
    }

    @Test
    void 처리_단계에서_만든_32603_응답도_메시지를_감추고_id_는_유지한다() throws Exception {
        var mapper = new McpServerConfig.SafeErrorJsonMapper(McpJsonDefaults.getMapper());
        var raw = new McpSchema.JSONRPCResponse("2.0", 9, null, new McpSchema.JSONRPCResponse.JSONRPCError(
                -32603, "Cannot deserialize value of type java.util.Map from String \"secret-arg\"", "detail"));
        var invalidParams = new McpSchema.JSONRPCResponse("2.0", 10, null,
                new McpSchema.JSONRPCResponse.JSONRPCError(-32602, "Unknown tool: invalid_tool_name", null));

        JsonNode body = JSON.readTree(mapper.writeValueAsString(raw));

        assertThat(body.at("/id").asInt()).isEqualTo(9);
        assertThat(body.at("/error/code").asInt()).isEqualTo(-32603);
        assertThat(body.at("/error/message").asString()).isEqualTo("내부 오류가 발생했습니다.");
        assertThat(body.at("/error").has("data")).isFalse();
        assertThat(JSON.readTree(mapper.writeValueAsString(invalidParams)).at("/error/message").asString())
                .isEqualTo("Unknown tool: invalid_tool_name");
    }

    @Test
    void GET_은_405() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/mcp");
        request.setServletPath("/api/mcp");
        request.setAttribute(McpTokenAuthenticationFilter.ATTR, new McpAuth(PRINCIPAL, 11L, Set.of("qa:read")));

        assertThat(send(request).getStatus()).isEqualTo(405);
    }
}
