package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpTokens;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** RFC 7591 동적 클라이언트 등록. 공개 클라이언트(시크릿 없음) + 인가 코드 + 리프레시 토큰만 지원한다. */
@Service
public class OAuthClientService {

    static final List<String> GRANT_TYPES = List.of("authorization_code", "refresh_token");
    static final List<String> RESPONSE_TYPES = List.of("code");
    static final String AUTH_METHOD_NONE = "none";

    private static final int MAX_REDIRECT_URIS = 5;
    private static final int MAX_NAME_LENGTH = 100;
    private static final String UNKNOWN_CLIENT = "Unknown client";

    private final McpOAuthClientRepository repository;
    private final RedirectUriPolicy redirectUriPolicy;

    public OAuthClientService(McpOAuthClientRepository repository, RedirectUriPolicy redirectUriPolicy) {
        this.repository = repository;
        this.redirectUriPolicy = redirectUriPolicy;
    }

    @Transactional
    public OAuthDto.RegisterResponse register(OAuthDto.RegisterRequest req) {
        if (req.tokenEndpointAuthMethod() != null && !AUTH_METHOD_NONE.equals(req.tokenEndpointAuthMethod())) {
            throw new OAuthException("invalid_client_metadata", "공개 클라이언트(token_endpoint_auth_method=none)만 지원합니다.");
        }
        if (hasNullElement(req.grantTypes()) || hasNullElement(req.responseTypes())
                || hasNullElement(req.redirectUris())) {
            throw new OAuthException("invalid_client_metadata", "목록 값에 빈(null) 항목이 있습니다.");
        }
        if (req.grantTypes() != null && !Set.copyOf(GRANT_TYPES).containsAll(req.grantTypes())) {
            throw new OAuthException("invalid_client_metadata", "grant_types 는 authorization_code, refresh_token 만 지원합니다.");
        }
        if (req.responseTypes() != null && !Set.copyOf(RESPONSE_TYPES).containsAll(req.responseTypes())) {
            throw new OAuthException("invalid_client_metadata", "response_types 는 code 만 지원합니다.");
        }
        List<String> redirectUris = validRedirectUris(req.redirectUris());
        String name = clientName(req.clientName());

        LocalDateTime now = LocalDateTime.now();
        McpOAuthClient client = repository.save(new McpOAuthClient(McpTokens.randomId(), name, redirectUris, now));
        return new OAuthDto.RegisterResponse(client.getClientId(), client.getClientName(), client.getRedirectUris(),
                GRANT_TYPES, RESPONSE_TYPES, AUTH_METHOD_NONE,
                now.atZone(ZoneId.systemDefault()).toEpochSecond());
    }

    private List<String> validRedirectUris(List<String> uris) {
        if (uris == null || uris.isEmpty() || uris.size() > MAX_REDIRECT_URIS) {
            throw new OAuthException("invalid_redirect_uri", "redirect_uris 는 1~" + MAX_REDIRECT_URIS + "개여야 합니다.");
        }
        for (String uri : uris) {
            if (!redirectUriPolicy.isRegistrable(uri)) {
                throw new OAuthException("invalid_redirect_uri", "허용되지 않는 redirect_uri 가 있습니다.");
            }
        }
        return uris.stream().distinct().toList();
    }

    /** JSON null 원소. Set.copyOf / contains(null) 이 NPE 를 던지기 전에 거른다. */
    private static boolean hasNullElement(List<String> values) {
        return values != null && values.stream().anyMatch(Objects::isNull);
    }

    private static String clientName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            return UNKNOWN_CLIENT;
        }
        if (name.length() <= MAX_NAME_LENGTH) {
            return name;
        }
        int end = MAX_NAME_LENGTH;
        if (Character.isHighSurrogate(name.charAt(end - 1))) {
            end--; // 서로게이트 쌍을 반으로 자르지 않는다
        }
        return name.substring(0, end);
    }
}
