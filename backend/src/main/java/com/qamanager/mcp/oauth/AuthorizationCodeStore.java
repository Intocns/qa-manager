package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpTokens;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

/**
 * 인가 코드(1회용, 60초). 코드 원문은 Redis 에도 남기지 않고 키는 코드의 SHA-256 hex 다.
 */
@Component
public class AuthorizationCodeStore {

    private static final String PREFIX = "mcp:oauth:code:";
    private static final Duration TTL = Duration.ofSeconds(60);
    private static final int MAX_CODE_LENGTH = 64;

    /** 코드에 묶인 승인 내용. 토큰 교환 때 client_id·redirect_uri·PKCE 를 이 값과 대조한다. */
    public record AuthorizationGrant(Long memberId, String clientId, String redirectUri, String codeChallenge,
                                     String scopes) {}

    private final StringRedisTemplate redis;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public AuthorizationCodeStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 코드를 만들어 저장하고 원문을 돌려준다. */
    public String issue(AuthorizationGrant g) {
        String code = McpTokens.randomId();
        redis.opsForValue().set(PREFIX + McpTokens.sha256Hex(code), mapper.writeValueAsString(g), TTL);
        return code;
    }

    /** 1회용 소비. 없거나 만료·사용됐으면 empty. */
    public Optional<AuthorizationGrant> consume(String code) {
        if (code == null || code.isBlank() || code.length() > MAX_CODE_LENGTH) {
            return Optional.empty();
        }
        String json = redis.opsForValue().getAndDelete(PREFIX + McpTokens.sha256Hex(code));
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(json, AuthorizationGrant.class));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }
}
