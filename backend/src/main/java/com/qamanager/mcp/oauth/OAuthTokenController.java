package com.qamanager.mcp.oauth;

import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/**
 * 토큰 엔드포인트(RFC 6749 §3.2)와 폐기 엔드포인트(RFC 7009). 본문은 application/x-www-form-urlencoded.
 * 인증 없이 열려 있으므로 토큰·폐기 엔드포인트는 각각 IP 당 분당 60회로 제한한다. 요청값은 로그에 남기지 않는다.
 */
@RestController
public class OAuthTokenController {

    private static final int TOKEN_LIMIT = 60;
    private static final Duration TOKEN_WINDOW = Duration.ofMinutes(1);
    private static final int REVOKE_LIMIT = 60;
    private static final Duration REVOKE_WINDOW = Duration.ofMinutes(1);
    private static final List<String> SINGLE_PARAMS = List.of(
            "grant_type", "client_id", "code", "redirect_uri", "code_verifier", "refresh_token");

    private final OAuthTokenService tokenService;
    private final McpRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public OAuthTokenController(OAuthTokenService tokenService, McpRateLimiter rateLimiter,
                                ClientIpResolver clientIpResolver) {
        this.tokenService = tokenService;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/api/oauth/token")
    public ResponseEntity<OAuthDto.TokenResponse> token(@RequestParam MultiValueMap<String, String> params,
                                                        HttpServletRequest request) {
        if (!rateLimiter.tryAcquire("token", clientIpResolver.resolve(request), TOKEN_LIMIT, TOKEN_WINDOW)) {
            throw ApiException.tooManyRequests("토큰 요청이 너무 많습니다. 잠시 후 다시 시도해주세요.");
        }
        rejectQueryString(request);
        for (String name : SINGLE_PARAMS) {
            List<String> values = params.get(name);
            if (values != null && values.size() > 1) {
                throw new OAuthException("invalid_request", name + " 파라미터가 여러 번 왔습니다.");
            }
        }
        String grantType = params.getFirst("grant_type");
        if (grantType == null || grantType.isBlank()) {
            throw new OAuthException("invalid_request", "grant_type 이 필요합니다.");
        }
        String clientId = params.getFirst("client_id");
        OAuthDto.TokenResponse body = switch (grantType) {
            case "authorization_code" -> tokenService.exchangeCode(clientId, params.getFirst("code"),
                    params.getFirst("redirect_uri"), params.getFirst("code_verifier"));
            case "refresh_token" -> tokenService.refresh(clientId, params.getFirst("refresh_token"));
            default -> throw new OAuthException("unsupported_grant_type",
                    "authorization_code, refresh_token 만 지원합니다.");
        };
        return noStore(ResponseEntity.ok()).body(body);
    }

    /** RFC 7009 §2.2: 모르는 토큰이어도 200. */
    @PostMapping("/api/oauth/revoke")
    public ResponseEntity<Void> revoke(@RequestParam MultiValueMap<String, String> params,
                                       HttpServletRequest request) {
        if (!rateLimiter.tryAcquire("revoke", clientIpResolver.resolve(request), REVOKE_LIMIT, REVOKE_WINDOW)) {
            throw ApiException.tooManyRequests("토큰 폐기 요청이 너무 많습니다. 잠시 후 다시 시도해주세요.");
        }
        rejectQueryString(request);
        tokenService.revoke(params.getFirst("token"));
        return noStore(ResponseEntity.ok()).build();
    }

    /**
     * RFC 6749 §3.2 / RFC 7009 §2.1: 값은 본문으로만 받는다. @RequestParam 은 URL 쿼리도 읽으므로
     * 쿼리스트링이 있으면 처리하지 않는다(토큰·코드가 URL 에 실려 로그·프록시에 남는 것을 막는다).
     */
    private static void rejectQueryString(HttpServletRequest request) {
        String query = request.getQueryString();
        if (query != null && !query.isEmpty()) {
            throw new OAuthException("invalid_request", "파라미터는 요청 본문(application/x-www-form-urlencoded)으로 보내야 합니다.");
        }
    }

    static ResponseEntity.BodyBuilder noStore(ResponseEntity.BodyBuilder builder) {
        return builder.cacheControl(CacheControl.noStore()).header("Pragma", "no-cache");
    }
}
