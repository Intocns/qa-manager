package com.qamanager.mcp.oauth;

/**
 * OAuth 엔드포인트 오류. {@link OAuthExceptionHandler} 가 400 {"error","error_description"} (RFC 6749 §5.2 / RFC 7591 §3.2.2) 로 응답한다.
 * description 에는 토큰·코드·요청값 원문을 넣지 않는다.
 */
public class OAuthException extends RuntimeException {

    private final String error;

    public OAuthException(String error, String description) {
        super(description);
        this.error = error;
    }

    public String getError() {
        return error;
    }

    public String getDescription() {
        return getMessage();
    }
}
