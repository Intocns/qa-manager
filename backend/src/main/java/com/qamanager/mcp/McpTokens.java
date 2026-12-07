package com.qamanager.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** MCP OAuth 토큰·식별자 생성과 해시. 토큰 원문은 DB 에 저장하지 않고 로그에도 남기지 않는다. */
public final class McpTokens {

    public static final String ACCESS_PREFIX = "qam_at_";
    public static final String REFRESH_PREFIX = "qam_rt_";

    private static final SecureRandom RANDOM = new SecureRandom();

    private McpTokens() {}

    /** prefix + base64url(32바이트, 패딩 없음) */
    public static String generate(String prefix) {
        return prefix + randomId();
    }

    /** SHA-256 hex (64자) */
    public static String sha256Hex(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** base64url(32바이트) — client_id, 인가 코드, 요청 id */
    public static String randomId() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
