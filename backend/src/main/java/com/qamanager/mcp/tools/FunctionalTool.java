package com.qamanager.mcp.tools;

import java.util.Map;
import java.util.function.BiFunction;

/** 이름·설명·스키마·처리 함수만으로 만드는 도구. 얇게 서비스를 감싸는 도구를 한 파일에 여러 개 둘 때 쓴다. */
public record FunctionalTool(String name, String scope, String description, Map<String, Object> inputSchema,
                             BiFunction<McpToolArgs, Long, Object> handler) implements McpTool {

    @Override
    public Object call(McpToolArgs args, Long memberId) {
        return handler.apply(args, memberId);
    }
}
