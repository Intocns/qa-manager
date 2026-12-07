package com.qamanager.mcp.oauth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.regex.Pattern;

/** PKCE(RFC 7636). S256 만 지원한다. */
public final class Pkce {

    /** RFC 7636 §4.1 code_verifier: unreserved 문자 43~128자. */
    private static final Pattern VERIFIER = Pattern.compile("[A-Za-z0-9\\-._~]{43,128}");
    /** code_challenge: base64url 문자 43~128자 (S256 이면 정확히 43자). */
    private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_\\-]{43,128}");

    private Pkce() {}

    public static boolean isValidChallenge(String codeChallenge) {
        return codeChallenge != null && CHALLENGE.matcher(codeChallenge).matches();
    }

    /** BASE64URL(SHA256(ASCII(code_verifier))) == code_challenge 를 상수 시간으로 비교한다. */
    public static boolean verifyS256(String codeVerifier, String codeChallenge) {
        if (codeVerifier == null || codeChallenge == null || !VERIFIER.matcher(codeVerifier).matches()) {
            return false;
        }
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        String computed = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        return MessageDigest.isEqual(computed.getBytes(StandardCharsets.US_ASCII),
                codeChallenge.getBytes(StandardCharsets.US_ASCII));
    }
}
