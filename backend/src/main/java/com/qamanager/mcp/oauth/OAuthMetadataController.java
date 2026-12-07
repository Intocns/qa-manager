package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** RFC 8414 인가 서버 메타데이터와 RFC 9728 보호 자원 메타데이터. */
@RestController
public class OAuthMetadataController {

    static final List<String> SCOPES = List.of("qa:read", "qa:write");

    private final McpProperties properties;

    public OAuthMetadataController(McpProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/.well-known/oauth-authorization-server")
    public OAuthDto.AuthorizationServerMetadata authorizationServer() {
        String issuer = properties.issuer();
        return new OAuthDto.AuthorizationServerMetadata(
                issuer,
                issuer + "/api/oauth/authorize",
                issuer + "/api/oauth/token",
                issuer + "/api/oauth/register",
                issuer + "/api/oauth/revoke",
                SCOPES,
                OAuthClientService.RESPONSE_TYPES,
                OAuthClientService.GRANT_TYPES,
                List.of("S256"),
                List.of(OAuthClientService.AUTH_METHOD_NONE),
                List.of(OAuthClientService.AUTH_METHOD_NONE));
    }

    /** 경로 접미사 형태(/api/mcp)가 표준이고, 접미사 없이 찾는 클라이언트를 위해 루트 형태도 같은 문서를 준다. */
    @GetMapping({"/.well-known/oauth-protected-resource/api/mcp", "/.well-known/oauth-protected-resource"})
    public OAuthDto.ProtectedResourceMetadata protectedResource() {
        return new OAuthDto.ProtectedResourceMetadata(
                properties.resourceUrl(),
                List.of(properties.issuer()),
                SCOPES,
                List.of("header"));
    }
}
