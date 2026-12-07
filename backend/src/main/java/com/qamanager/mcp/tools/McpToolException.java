package com.qamanager.mcp.tools;

/** 도구 입력 오류. 메시지는 그대로 MCP 도구 오류 결과(isError=true)로 AI 에게 전달된다. */
public class McpToolException extends RuntimeException {

    public McpToolException(String message) {
        super(message);
    }
}
