package com.qamanager.mcp.oauth;

import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpRateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** RFC 7591 동적 클라이언트 등록. 인증 없이 열려 있으므로 IP 당 분당 10회로 제한한다. */
@RestController
public class OAuthClientController {

    private static final int REGISTER_LIMIT = 10;
    private static final Duration REGISTER_WINDOW = Duration.ofMinutes(1);

    private final OAuthClientService clientService;
    private final McpRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public OAuthClientController(OAuthClientService clientService, McpRateLimiter rateLimiter,
                                 ClientIpResolver clientIpResolver) {
        this.clientService = clientService;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/api/oauth/register")
    public ResponseEntity<OAuthDto.RegisterResponse> register(@RequestBody OAuthDto.RegisterRequest req,
                                                              HttpServletRequest request) {
        String ip = clientIpResolver.resolve(request);
        if (!rateLimiter.tryAcquire("register", ip, REGISTER_LIMIT, REGISTER_WINDOW)) {
            throw ApiException.tooManyRequests("클라이언트 등록 요청이 너무 많습니다. 잠시 후 다시 시도해주세요.");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(clientService.register(req));
    }
}
