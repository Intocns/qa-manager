package com.qamanager.mcp.oauth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PkceTest {

    @Test
    void PKCE_S256_검증() { // RFC 7636 부록 B 벡터
        assertThat(Pkce.verifyS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")).isTrue();
        assertThat(Pkce.verifyS256("wrong", "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")).isFalse();
    }

    @Test
    void 빈_값은_거짓() {
        assertThat(Pkce.verifyS256(null, "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")).isFalse();
        assertThat(Pkce.verifyS256("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", null)).isFalse();
        assertThat(Pkce.verifyS256("", "")).isFalse();
    }

    @Test
    void code_challenge_형식() {
        assertThat(Pkce.isValidChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")).isTrue();
        assertThat(Pkce.isValidChallenge("a".repeat(128))).isTrue();
        assertThat(Pkce.isValidChallenge("a".repeat(42))).isFalse();
        assertThat(Pkce.isValidChallenge("a".repeat(129))).isFalse();
        assertThat(Pkce.isValidChallenge("a".repeat(42) + "=")).isFalse();
        assertThat(Pkce.isValidChallenge("a".repeat(42) + "+")).isFalse();
        assertThat(Pkce.isValidChallenge(null)).isFalse();
    }
}
