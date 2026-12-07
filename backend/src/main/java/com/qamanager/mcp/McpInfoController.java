package com.qamanager.mcp;

import com.qamanager.auth.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 설정 > MCP 페이지용 API. 기존 로그인 쿠키로 인증한다(MCP_ENABLED=false 여도 열려 있다). */
@RestController
@RequestMapping("/api/mcp")
public class McpInfoController {

    private final McpConnectionService connectionService;
    private final McpProperties properties;

    public McpInfoController(McpConnectionService connectionService, McpProperties properties) {
        this.connectionService = connectionService;
        this.properties = properties;
    }

    @GetMapping("/info")
    public McpDto.InfoResponse info() {
        CurrentUser.getOrThrow();
        return new McpDto.InfoResponse(properties.enabled(), properties.enabled() ? properties.resourceUrl() : null);
    }

    @GetMapping("/connections")
    public List<McpDto.ConnectionResponse> connections() {
        return connectionService.list(CurrentUser.getIdOrThrow());
    }

    @DeleteMapping("/connections/{id}")
    public ResponseEntity<Void> revoke(@PathVariable Long id) {
        connectionService.revoke(CurrentUser.getIdOrThrow(), id);
        return ResponseEntity.noContent().build();
    }
}
