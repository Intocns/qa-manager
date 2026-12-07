package com.qamanager.mcp;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class McpTokensTest {

    @Test
    void 토큰은_접두사와_충분한_길이를_갖고_매번_다르다() {
        String a = McpTokens.generate(McpTokens.ACCESS_PREFIX), b = McpTokens.generate(McpTokens.ACCESS_PREFIX);
        assertThat(a).startsWith("qam_at_").hasSizeGreaterThanOrEqualTo(7 + 43).doesNotContain("=", "+", "/");
        assertThat(a).isNotEqualTo(b);
        assertThat(McpTokens.sha256Hex(a)).hasSize(64).isEqualTo(McpTokens.sha256Hex(a)).isNotEqualTo(McpTokens.sha256Hex(b));
    }

    @Test
    void 리프레시_토큰은_rt_접두사를_갖는다() {
        assertThat(McpTokens.generate(McpTokens.REFRESH_PREFIX)).startsWith("qam_rt_");
    }

    @Test
    void 임의_식별자는_패딩_없는_base64url_이고_매번_다르다() {
        String a = McpTokens.randomId(), b = McpTokens.randomId();
        assertThat(a).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void sha256Hex_는_알려진_값과_일치한다() {
        assertThat(McpTokens.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
