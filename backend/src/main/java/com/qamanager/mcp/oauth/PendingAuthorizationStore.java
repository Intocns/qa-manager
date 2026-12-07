package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpTokens;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

/**
 * 동의 대기 중인 인가 요청. 검증을 통과한 /authorize 요청을 Redis 에 10분 보관하고,
 * 동의 화면은 조회(find)만, 허용/거부 결정은 1회 소비(consume)한다.
 */
@Component
public class PendingAuthorizationStore {

    private static final String PREFIX = "mcp:oauth:pending:";
    private static final Duration TTL = Duration.ofMinutes(10);
    private static final int MAX_ID_LENGTH = 64;

    /** state 는 요청에 없으면 null. scopes 는 공백으로 구분한 정규화된 범위. */
    public record PendingAuthorization(String clientId, String clientName, String redirectUri, String state,
                                       String codeChallenge, String scopes) {}

    private final StringRedisTemplate redis;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public PendingAuthorizationStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 저장하고 요청 id 를 돌려준다. */
    public String save(PendingAuthorization p) {
        String id = McpTokens.randomId();
        redis.opsForValue().set(PREFIX + id, mapper.writeValueAsString(p), TTL);
        return id;
    }

    public Optional<PendingAuthorization> find(String id) {
        if (!isPlausible(id)) {
            return Optional.empty();
        }
        return parse(redis.opsForValue().get(PREFIX + id));
    }

    /** 1회용 소비. 없거나 만료됐으면 empty. */
    public Optional<PendingAuthorization> consume(String id) {
        if (!isPlausible(id)) {
            return Optional.empty();
        }
        return parse(redis.opsForValue().getAndDelete(PREFIX + id));
    }

    private static boolean isPlausible(String id) {
        return id != null && !id.isBlank() && id.length() <= MAX_ID_LENGTH;
    }

    private Optional<PendingAuthorization> parse(String json) {
        if (json == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(json, PendingAuthorization.class));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }
}
