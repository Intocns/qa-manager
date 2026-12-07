package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpTokens;
import com.qamanager.mcp.oauth.AuthorizationCodeStore.AuthorizationGrant;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class AuthorizationCodeStoreTest {

    private final FakeRedis redis = new FakeRedis();
    private final AuthorizationCodeStore store = new AuthorizationCodeStore(redis.template);

    private static AuthorizationGrant sample() {
        return new AuthorizationGrant(7L, "client-1", "http://localhost:9999/cb",
                "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", "qa:read");
    }

    @Test
    void 인가_코드는_한_번만_소비되고_코드_원문은_키에_쓰이지_않는다() {
        String code = store.issue(sample());
        assertThat(code).hasSizeGreaterThanOrEqualTo(40).doesNotContain("=", "+", "/");

        assertThat(redis.backing).hasSize(1);
        String key = redis.backing.keySet().iterator().next();
        assertThat(key).doesNotContain(code).endsWith(McpTokens.sha256Hex(code));
        assertThat(redis.backing.get(key)).doesNotContain(code);
        assertThat(redis.ttls.get(key)).isEqualTo(Duration.ofSeconds(60));

        assertThat(store.consume(code)).contains(sample());
        assertThat(store.consume(code)).isEmpty();
    }

    @Test
    void 모르는_코드나_비정상_입력은_빈_값() {
        assertThat(store.consume("nope")).isEmpty();
        assertThat(store.consume(null)).isEmpty();
        assertThat(store.consume("")).isEmpty();
        assertThat(store.consume("x".repeat(200))).isEmpty();
    }
}
