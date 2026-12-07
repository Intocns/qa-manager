package com.qamanager.mcp.oauth;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * OAuth 엔드포인트 전용 오류 응답(RFC 6749 §5.2 형식). 전역 핸들러보다 먼저 적용되도록 우선순위를 높인다.
 * 여기서 다루지 않는 예외(ApiException 등)는 전역 핸들러로 간다.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "com.qamanager.mcp.oauth")
public class OAuthExceptionHandler {

    /** 토큰 엔드포인트 오류 응답도 캐시하지 않는다(RFC 6749 §5.1·§5.2). */
    @ExceptionHandler(OAuthException.class)
    public ResponseEntity<OAuthDto.ErrorResponse> handleOAuth(OAuthException ex) {
        return OAuthTokenController.noStore(ResponseEntity.badRequest()).body(new OAuthDto.ErrorResponse(ex.getError(), ex.getDescription()));
    }

    /** 깨진 JSON 은 전역 핸들러에서 500 이 되므로 여기서 400 으로 답한다. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<OAuthDto.ErrorResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(new OAuthDto.ErrorResponse("invalid_client_metadata", "요청 본문을 읽을 수 없습니다."));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<OAuthDto.ErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .body(new OAuthDto.ErrorResponse("invalid_request", "Content-Type 은 application/json 이어야 합니다."));
    }
}
