package com.qamanager.mcp;

import com.qamanager.auth.AuthPrincipal;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** /api/mcp 요청을 인증한 결과. {@link McpTokenAuthenticationFilter#ATTR} 요청 속성으로 도구 처리에 넘긴다. */
public record McpAuth(AuthPrincipal principal, Long connectionId, Set<String> scopes) {

    public McpAuth {
        scopes = Collections.unmodifiableSet(new LinkedHashSet<>(scopes)); // 순서 유지(qa:read qa:write)
    }
}
