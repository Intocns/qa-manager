package com.qamanager.mcp.tools;

/** 도구 호출 결과. jsonText 는 MCP text content 로, isError 는 MCP 도구 오류 표시로 나간다. */
public record ToolResult(String jsonText, boolean isError) {}
