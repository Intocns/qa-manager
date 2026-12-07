package com.qamanager.mcp.oauth;

import com.qamanager.mcp.oauth.PendingAuthorizationStore.PendingAuthorization;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class PendingAuthorizationStoreTest {

    private final FakeRedis redis = new FakeRedis();
    private final PendingAuthorizationStore store = new PendingAuthorizationStore(redis.template);

    private static PendingAuthorization sample() {
        return new PendingAuthorization("client-1", "Claude", "https://claude.ai/api/mcp/auth_callback",
                "st-1", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", "qa:read qa:write");
    }

    @Test
    void 인가_요청은_조회해도_남고_소비하면_사라진다() {
        String id = store.save(sample());
        assertThat(id).hasSizeGreaterThanOrEqualTo(40);
        assertThat(redis.ttls.values()).containsExactly(Duration.ofMinutes(10));

        assertThat(store.find(id)).contains(sample());
        assertThat(store.find(id)).contains(sample());
        assertThat(store.consume(id)).contains(sample());
        assertThat(store.consume(id)).isEmpty();
        assertThat(store.find(id)).isEmpty();
    }

    @Test
    void state_가_없는_요청도_그대로_돌려준다() {
        PendingAuthorization p = new PendingAuthorization("c", "n", "http://localhost/cb", null, "x".repeat(43), "qa:read");
        assertThat(store.consume(store.save(p))).contains(p);
    }

    @Test
    void 모르는_id_나_비정상_입력은_빈_값() {
        assertThat(store.find("nope")).isEmpty();
        assertThat(store.find(null)).isEmpty();
        assertThat(store.consume(" ")).isEmpty();
        assertThat(store.consume("x".repeat(200))).isEmpty();
    }

    @Test
    void 깨진_값은_빈_값() {
        redis.backing.put("mcp:oauth:pending:broken", "{not json");
        assertThat(store.find("broken")).isEmpty();
    }
}
