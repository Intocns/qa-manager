package com.qamanager.mcp.tools;

import com.qamanager.mcp.McpAuth;
import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.McpTokenAuthenticationFilter;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpError;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * MCP 프로토콜 계층 — 공식 MCP Java SDK 의존은 이 파일에만 둔다.
 *
 * - 전송: SDK 의 무상태 Streamable HTTP 서블릿({@link HttpServletStatelessServerTransport}). 서버 메모리 세션이 없어
 *   블루/그린 두 인스턴스가 번갈아 받아도 된다. GET 은 405, 본문 1MB 초과는 413, 배치(JSON 배열)는 -32600.
 * - 서블릿은 정확히 /api/mcp 에만 매핑한다. 인증은 앞단 {@link McpTokenAuthenticationFilter} 가 하고,
 *   요청 속성 {@link McpTokenAuthenticationFilter#ATTR} 에 {@link McpAuth} 가 없으면 여기서 401 로 끝낸다.
 * - 도구 핸들러는 요청 스레드에서 바로 실행한다(immediateExecution) — SecurityContext·트랜잭션이 그대로 이어진다.
 * - 입력 검증은 SDK 의 JSON Schema 검증 대신 {@link McpToolArgs} 가 한다("12" 같은 숫자 문자열 허용, 한글 메시지).
 * - tools/call 이면 도구 이름을 요청 속성 {@link #TOOL_ATTR} 에 남긴다(감사 로그용, 인자는 남기지 않는다).
 */
@Configuration
public class McpServerConfig {

    public static final String SERVER_NAME = "qa-manager";
    public static final String SERVER_VERSION = "1.0.0";
    public static final int MAX_REQUEST_BYTES = 1024 * 1024;
    /** tools/call 의 도구 이름을 담는 요청 속성. RequestLoggingFilter 가 읽는다. */
    public static final String TOOL_ATTR = "mcp.tool";

    private static final String CTX_AUTH = "auth";
    private static final String CTX_REQUEST = "request";

    @Bean
    public ServletRegistrationBean<McpEndpointServlet> mcpEndpointServlet(ObjectProvider<McpToolRegistry> registry,
                                                                         McpProperties properties) {
        // 서블릿 등록은 웹 서버 기동 중(JPA 준비 전)에 만들어지므로 도구·서비스 빈은 첫 요청 때 가져온다.
        ServletRegistrationBean<McpEndpointServlet> bean = new ServletRegistrationBean<>(
                new McpEndpointServlet(() -> createTransport(registry.getObject()), properties),
                McpTokenAuthenticationFilter.MCP_PATH);
        bean.setName("mcpEndpoint");
        return bean;
    }

    /** SDK 무상태 서버를 만들고 도구를 연결한 전송(서블릿)을 돌려준다. */
    static HttpServletStatelessServerTransport createTransport(McpToolRegistry registry) {
        HttpServletStatelessServerTransport transport = HttpServletStatelessServerTransport.builder()
                .messageEndpoint(McpTokenAuthenticationFilter.MCP_PATH)
                .jsonMapper(new SafeErrorJsonMapper(McpJsonDefaults.getMapper()))
                .maxRequestSize(MAX_REQUEST_BYTES)
                .contextExtractor(request -> {
                    Map<String, Object> metadata = new HashMap<>();
                    metadata.put(CTX_REQUEST, request);
                    if (request.getAttribute(McpTokenAuthenticationFilter.ATTR) instanceof McpAuth auth) {
                        metadata.put(CTX_AUTH, auth);
                    }
                    return McpTransportContext.create(metadata);
                })
                .build();

        List<McpStatelessServerFeatures.SyncToolSpecification> specs = registry.tools().stream()
                .map(tool -> McpStatelessServerFeatures.SyncToolSpecification.builder()
                        .tool(McpSchema.Tool.builder()
                                .name(tool.name())
                                .description(tool.description())
                                .inputSchema(tool.inputSchema())
                                .build())
                        .callHandler((ctx, call) -> callTool(registry, ctx, call))
                        .build())
                .toList();

        // 서버 객체는 전송에 요청 처리기를 연결하는 역할이라 따로 들고 있지 않는다(종료는 서블릿 destroy 가 맡는다).
        McpServer.sync(transport)
                .serverInfo(SERVER_NAME, SERVER_VERSION)
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .immediateExecution(true)
                .validateToolInputs(false)
                .tools(specs)
                .build();
        return transport;
    }

    private static McpSchema.CallToolResult callTool(McpToolRegistry registry, McpTransportContext ctx,
                                                     McpSchema.CallToolRequest call) {
        if (ctx.get(CTX_REQUEST) instanceof HttpServletRequest request) {
            request.setAttribute(TOOL_ATTR, call.name());
        }
        if (!(ctx.get(CTX_AUTH) instanceof McpAuth auth)) { // 서블릿이 먼저 막으므로 오지 않는다
            return McpSchema.CallToolResult.builder().addTextContent("{\"error\":\"인증이 필요합니다.\"}")
                    .isError(true).build();
        }
        ToolResult result = registry.call(call.name(), call.arguments(), auth);
        return McpSchema.CallToolResult.builder()
                .addTextContent(result.jsonText())
                .isError(result.isError())
                .build();
    }

    /**
     * 전송 계층 오류 본문 보정. SDK 2.2 의 서블릿 전송은 전송 단계 오류(형식 오류·배치·Content-Type 등)에서
     * McpError 예외 객체를 그대로 직렬화해 스택 트레이스가 응답에 실린다. 여기서 JSON-RPC 오류 형식
     * {"jsonrpc":"2.0","id":null,"error":{code,message}} 으로 바꾸고, 내부 오류(-32603)의 메시지는 감춘다.
     * 처리 단계에서 만들어진 -32603 응답(JSONRPCResponse)도 메시지를 일반 문구로 바꾸고 data 를 뺀다.
     */
    static final class SafeErrorJsonMapper implements McpJsonMapper {

        static final String INTERNAL_ERROR_MESSAGE = "내부 오류가 발생했습니다.";

        private final McpJsonMapper delegate;

        SafeErrorJsonMapper(McpJsonMapper delegate) {
            this.delegate = delegate;
        }

        @Override
        public String writeValueAsString(Object value) throws IOException {
            if (value instanceof McpError error) {
                McpSchema.JSONRPCResponse.JSONRPCError rpcError = error.getJsonRpcError();
                int code = rpcError == null ? McpSchema.ErrorCodes.INTERNAL_ERROR : rpcError.code();
                String message = rpcError == null || code == McpSchema.ErrorCodes.INTERNAL_ERROR
                        ? INTERNAL_ERROR_MESSAGE : rpcError.message();
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("jsonrpc", McpSchema.JSONRPC_VERSION);
                body.put("id", null);
                body.put("error", Map.of("code", code, "message", message));
                return delegate.writeValueAsString(body);
            }
            if (value instanceof McpSchema.JSONRPCResponse response && response.error() != null
                    && Objects.equals(response.error().code(), McpSchema.ErrorCodes.INTERNAL_ERROR)) {
                // 처리 단계 예외(onErrorResume)는 원본 예외 메시지를 -32603 에 담는다 — 내부 클래스·입력 조각이 실릴 수 있다
                return delegate.writeValueAsString(new McpSchema.JSONRPCResponse(response.jsonrpc(), response.id(),
                        null, new McpSchema.JSONRPCResponse.JSONRPCError(McpSchema.ErrorCodes.INTERNAL_ERROR,
                                INTERNAL_ERROR_MESSAGE, null)));
            }
            return delegate.writeValueAsString(value);
        }

        @Override
        public <T> T readValue(String content, Class<T> type) throws IOException {
            return delegate.readValue(content, type);
        }

        @Override
        public <T> T readValue(byte[] content, Class<T> type) throws IOException {
            return delegate.readValue(content, type);
        }

        @Override
        public <T> T readValue(String content, TypeRef<T> type) throws IOException {
            return delegate.readValue(content, type);
        }

        @Override
        public <T> T readValue(byte[] content, TypeRef<T> type) throws IOException {
            return delegate.readValue(content, type);
        }

        @Override
        public <T> T convertValue(Object fromValue, Class<T> type) {
            return delegate.convertValue(fromValue, type);
        }

        @Override
        public <T> T convertValue(Object fromValue, TypeRef<T> type) {
            return delegate.convertValue(fromValue, type);
        }

        @Override
        public byte[] writeValueAsBytes(Object value) throws IOException {
            return writeValueAsString(value).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** McpAuth 가 있는 요청만 SDK 전송으로 넘기는 서블릿. */
    public static class McpEndpointServlet extends HttpServlet {

        private final transient Supplier<HttpServlet> delegateFactory;
        private final transient McpProperties properties;
        private transient volatile HttpServlet delegate;

        McpEndpointServlet(Supplier<HttpServlet> delegateFactory, McpProperties properties) {
            this.delegateFactory = delegateFactory;
            this.properties = properties;
        }

        @Override
        protected void service(HttpServletRequest request, HttpServletResponse response)
                throws ServletException, IOException {
            if (!(request.getAttribute(McpTokenAuthenticationFilter.ATTR) instanceof McpAuth)) {
                McpTokenAuthenticationFilter.writeUnauthorized(response, properties, false);
                return;
            }
            delegate().service((ServletRequest) request, (ServletResponse) response);
        }

        private HttpServlet delegate() {
            HttpServlet current = delegate;
            if (current == null) {
                synchronized (this) {
                    current = delegate;
                    if (current == null) {
                        current = delegateFactory.get();
                        delegate = current;
                    }
                }
            }
            return current;
        }

        @Override
        public void destroy() {
            HttpServlet current = delegate;
            if (current != null) {
                current.destroy();
            }
            super.destroy();
        }
    }
}
