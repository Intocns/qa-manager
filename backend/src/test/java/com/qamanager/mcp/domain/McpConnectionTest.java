package com.qamanager.mcp.domain;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class McpConnectionTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 12, 0);

    private McpConnection connectionCreatedAt(LocalDateTime createdAt) {
        return new McpConnection(null, null, "qa:read qa:write", createdAt);
    }

    @Test
    void 연결은_폐기되거나_90일이_지나면_쓸_수_없다() {
        assertThat(connectionCreatedAt(NOW.minusDays(89)).isUsable(NOW, 90)).isTrue();
        assertThat(connectionCreatedAt(NOW.minusDays(90)).isUsable(NOW, 90)).isFalse();

        McpConnection revoked = connectionCreatedAt(NOW.minusDays(1));
        revoked.revoke(NOW);
        assertThat(revoked.getRevokedAt()).isEqualTo(NOW);
        assertThat(revoked.isUsable(NOW, 90)).isFalse();
    }

    @Test
    void 마지막_사용_시각은_5분에_한_번만_갱신된다() {
        McpConnection c = connectionCreatedAt(NOW.minusDays(1));
        assertThat(c.touchIfStale(NOW)).isTrue();
        assertThat(c.getLastUsedAt()).isEqualTo(NOW);

        assertThat(c.touchIfStale(NOW.plusMinutes(4))).isFalse();
        assertThat(c.getLastUsedAt()).isEqualTo(NOW);

        assertThat(c.touchIfStale(NOW.plusMinutes(5))).isTrue();
        assertThat(c.getLastUsedAt()).isEqualTo(NOW.plusMinutes(5));
    }

    @Test
    void 범위는_공백으로_나눠_집합이_된다() {
        assertThat(connectionCreatedAt(NOW).scopeSet()).containsExactlyInAnyOrder("qa:read", "qa:write");
        assertThat(new McpConnection(null, null, "", NOW).scopeSet()).isEmpty();
    }
}
