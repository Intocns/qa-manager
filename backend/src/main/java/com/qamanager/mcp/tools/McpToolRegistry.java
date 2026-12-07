package com.qamanager.mcp.tools;

import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpAuth;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 도구 목록과 호출. 범위 검사·예외 → 도구 오류 결과 변환을 한 곳에서 한다.
 *
 * - 범위 부족 · {@link McpToolException} · {@link ApiException} → isError=true + 그 메시지.
 * - 그 외 예외 → isError=true "내부 오류가 발생했습니다." 로그에는 도구 이름·예외 종류·발생 위치만 남긴다(메시지·인자 없음).
 * - 메시지가 없는 예외는 "요청을 처리하지 못했습니다."
 */
@Component
public class McpToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(McpToolRegistry.class);
    private static final String INTERNAL_ERROR = "내부 오류가 발생했습니다.";
    private static final String FALLBACK_ERROR = "요청을 처리하지 못했습니다.";

    private final Map<String, McpTool> tools = new LinkedHashMap<>();
    private final JsonMapper jsonMapper;

    public McpToolRegistry(List<McpTool> tools, JsonMapper jsonMapper) {
        for (McpTool tool : tools) {
            if (this.tools.putIfAbsent(tool.name(), tool) != null) {
                throw new IllegalStateException("MCP 도구 이름이 중복됩니다: " + tool.name());
            }
        }
        this.jsonMapper = jsonMapper;
    }

    public List<McpTool> tools() {
        return List.copyOf(tools.values());
    }

    public ToolResult call(String name, Map<String, Object> rawArgs, McpAuth auth) {
        McpTool tool = tools.get(name);
        if (tool == null) {
            return error("알 수 없는 도구입니다: " + name);
        }
        if (!auth.scopes().contains(tool.scope())) {
            return error("이 연결에는 " + tool.scope() + " 권한이 없습니다. 연결을 다시 승인해 주세요.");
        }
        try {
            Object result = tool.call(new McpToolArgs(rawArgs), auth.principal().id());
            return new ToolResult(jsonMapper.writeValueAsString(result), false);
        } catch (McpToolException | ApiException e) {
            return error(e.getMessage());
        } catch (RuntimeException e) {
            // 예외 메시지·스택 트레이스에는 인자 값이 실릴 수 있어 남기지 않는다 — 도구 이름·예외 종류·발생 위치만.
            StackTraceElement[] trace = e.getStackTrace();
            log.error("MCP 도구 실행 실패 tool={} connectionId={} exception={} at={}", name, auth.connectionId(),
                    e.getClass().getName(), trace.length > 0 ? trace[0] : "?");
            return error(INTERNAL_ERROR);
        }
    }

    private ToolResult error(String message) {
        String text = message == null || message.isBlank() ? FALLBACK_ERROR : message;
        return new ToolResult(jsonMapper.writeValueAsString(Map.of("error", text)), true);
    }
}
