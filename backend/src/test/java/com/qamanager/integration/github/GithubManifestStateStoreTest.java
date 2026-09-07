package com.qamanager.integration.github;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GithubManifestStateStoreTest {

    private final Map<String, String> backing = new HashMap<>();
    private GithubManifestStateStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        doAnswer(inv -> { backing.put(inv.getArgument(0), inv.getArgument(1)); return null; })
            .when(ops).set(anyString(), anyString(), any(Duration.class));
        when(ops.getAndDelete(anyString())).thenAnswer(inv -> backing.remove(inv.<String>getArgument(0)));
        store = new GithubManifestStateStore(redis);
    }

    @Test
    void 발급한_state_는_같은_관리자만_한_번_소비할_수_있다() {
        String state = store.issue(7L, "my-org");
        assertThat(state).hasSizeGreaterThanOrEqualTo(40).doesNotContain("=", "+", "/");

        assertThat(store.consume(state, 8L)).as("다른 관리자").isEmpty();
        // 다른 관리자의 시도로 이미 소비됐으므로 원래 관리자도 실패한다 (1회용)
        assertThat(store.consume(state, 7L)).isEmpty();
    }

    @Test
    void 조직을_함께_돌려주고_두_번째_소비는_실패한다() {
        String state = store.issue(7L, "my-org");
        var issued = store.consume(state, 7L);
        assertThat(issued).isPresent();
        assertThat(issued.get().adminId()).isEqualTo(7L);
        assertThat(issued.get().organization()).isEqualTo("my-org");
        assertThat(store.consume(state, 7L)).isEmpty();
    }

    @Test
    void 개인_계정_흐름은_organization_이_null_이다() {
        String state = store.issue(7L, "  ");
        assertThat(store.consume(state, 7L)).get().extracting(GithubManifestStateStore.Issued::organization).isNull();
    }

    @Test
    void 모르는_값이나_비정상_입력은_거부한다() {
        assertThat(store.consume("nope", 7L)).isEmpty();
        assertThat(store.consume(null, 7L)).isEmpty();
        assertThat(store.consume("x".repeat(200), 7L)).isEmpty();
        assertThat(store.consume("abc", null)).isEmpty();
    }
}
