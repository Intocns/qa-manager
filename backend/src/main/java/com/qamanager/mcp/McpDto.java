package com.qamanager.mcp;

import java.time.LocalDateTime;
import java.util.List;

public class McpDto {

    /** GET /api/mcp/connections 한 줄. expiresAt = createdAt + 연결 절대 수명. */
    public record ConnectionResponse(
        Long id,
        String clientName,
        List<String> scopes,
        LocalDateTime createdAt,
        LocalDateTime lastUsedAt,
        LocalDateTime expiresAt
    ) {}

    /** GET /api/mcp/info — 비활성이면 serverUrl 은 null. */
    public record InfoResponse(boolean enabled, String serverUrl) {}
}
