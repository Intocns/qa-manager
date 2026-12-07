package com.qamanager.mcp.tools;

import java.util.Map;

/**
 * MCP 도구 하나. MCP 라이브러리와 무관한 추상화 — 라이브러리 연결은 {@link McpServerConfig} 에서만 한다.
 *
 * 빈(@Component)으로 두면 {@link McpToolRegistry} 가 모두 모은다.
 */
public interface McpTool {

    String SCOPE_READ = "qa:read";
    String SCOPE_WRITE = "qa:write";

    /** 도구 이름 (snake_case, 서버 안에서 유일). */
    String name();

    /** AI 가 읽는 설명. 언제·어떻게 쓰는지 적는다. */
    String description();

    /** 필요한 범위: {@link #SCOPE_READ} 또는 {@link #SCOPE_WRITE}. */
    String scope();

    /** 입력 JSON Schema (type: object). */
    Map<String, Object> inputSchema();

    /**
     * 도구 실행. 반환값은 JSON 으로 직렬화되어 text content 가 된다.
     * 잘못된 입력은 {@link McpToolException}, 서비스 오류는 기존 ApiException 을 그대로 던진다.
     */
    Object call(McpToolArgs args, Long memberId);
}
