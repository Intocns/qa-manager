package com.qamanager.mcp.oauth;

import com.qamanager.auth.CurrentUser;
import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.McpRateLimiter;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import com.qamanager.mcp.oauth.AuthorizationCodeStore.AuthorizationGrant;
import com.qamanager.mcp.oauth.PendingAuthorizationStore.PendingAuthorization;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * OAuth 인가 엔드포인트와 동의 API.
 *
 * - client_id·redirect_uri 가 확인되기 전 오류는 리다이렉트하지 않고 400 HTML(요청값을 되비추지 않는 고정 문구).
 * - 그 뒤의 오류는 redirect_uri 로 error(+state) 를 붙여 보낸다(RFC 6749 §4.1.2.1).
 * - 통과하면 요청을 Redis 에 보관하고 프론트 동의 화면으로 302. 결정은 로그인한 사용자가 POST 로 한다.
 * - 인증 없이 열려 있고 요청마다 Redis 에 10분짜리 항목을 쓰므로 IP 당 분당 30회로 제한한다.
 * 인가 코드·code_challenge·state 는 로그에 남기지 않는다.
 */
@RestController
public class OAuthAuthorizeController {

    static final int MAX_STATE_LENGTH = 500;

    private static final int AUTHORIZE_LIMIT = 30;
    private static final Duration AUTHORIZE_WINDOW = Duration.ofMinutes(1);

    private static final List<String> SINGLE_PARAMS = List.of(
            "response_type", "code_challenge", "code_challenge_method", "scope", "resource");

    private static final String INVALID_CLIENT_HTML = """
            <!DOCTYPE html>
            <html lang="ko">
            <head><meta charset="utf-8"><title>연결할 수 없습니다</title></head>
            <body>
            <h1>연결할 수 없습니다</h1>
            <p>등록되지 않은 클라이언트이거나 허용되지 않은 리다이렉트 주소입니다. 연결을 시도한 AI 도구에서 다시 시도해 주세요.</p>
            </body>
            </html>
            """;

    private final McpOAuthClientRepository clientRepository;
    private final RedirectUriPolicy redirectUriPolicy;
    private final McpProperties properties;
    private final PendingAuthorizationStore pendingStore;
    private final AuthorizationCodeStore codeStore;
    private final McpRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;

    public OAuthAuthorizeController(McpOAuthClientRepository clientRepository, RedirectUriPolicy redirectUriPolicy,
                                    McpProperties properties, PendingAuthorizationStore pendingStore,
                                    AuthorizationCodeStore codeStore, McpRateLimiter rateLimiter,
                                    ClientIpResolver clientIpResolver) {
        this.clientRepository = clientRepository;
        this.redirectUriPolicy = redirectUriPolicy;
        this.properties = properties;
        this.pendingStore = pendingStore;
        this.codeStore = codeStore;
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/api/oauth/authorize")
    public ResponseEntity<String> authorize(@RequestParam MultiValueMap<String, String> params,
                                            HttpServletRequest request) {
        if (!rateLimiter.tryAcquire("authorize", clientIpResolver.resolve(request), AUTHORIZE_LIMIT, AUTHORIZE_WINDOW)) {
            throw ApiException.tooManyRequests("인가 요청이 너무 많습니다. 잠시 후 다시 시도해주세요.");
        }
        if (isRepeated(params, "client_id") || isRepeated(params, "redirect_uri")) {
            return invalidClient();
        }
        String clientId = params.getFirst("client_id");
        String redirectUri = params.getFirst("redirect_uri");
        McpOAuthClient client = clientId == null ? null : clientRepository.findByClientId(clientId).orElse(null);
        if (client == null || redirectUri == null || !redirectUriPolicy.matches(client.getRedirectUris(), redirectUri)) {
            return invalidClient();
        }

        String state = params.getFirst("state");
        if (isRepeated(params, "state") || (state != null && state.length() > MAX_STATE_LENGTH)) {
            return redirect(errorUrl(redirectUri, "invalid_request", null)); // 이상한 state 는 되돌려 보내지 않는다
        }
        if (state != null && state.isEmpty()) {
            state = null;
        }
        if (SINGLE_PARAMS.stream().anyMatch(name -> isRepeated(params, name))) {
            return redirect(errorUrl(redirectUri, "invalid_request", state));
        }
        if (!"code".equals(params.getFirst("response_type"))) {
            return redirect(errorUrl(redirectUri, "unsupported_response_type", state));
        }
        String codeChallenge = params.getFirst("code_challenge");
        if (!"S256".equals(params.getFirst("code_challenge_method")) || !Pkce.isValidChallenge(codeChallenge)) {
            return redirect(errorUrl(redirectUri, "invalid_request", state));
        }
        String resource = params.getFirst("resource");
        if (resource != null && !resource.equals(properties.resourceUrl())) {
            return redirect(errorUrl(redirectUri, "invalid_target", state));
        }
        String scopes = normalizeScopes(params.getFirst("scope"));
        if (scopes == null) {
            return redirect(errorUrl(redirectUri, "invalid_scope", state));
        }

        String requestId = pendingStore.save(new PendingAuthorization(client.getClientId(), client.getClientName(),
                redirectUri, state, codeChallenge, scopes));
        return redirect(properties.consentUrl(requestId));
    }

    @GetMapping("/api/oauth/authorize/pending/{id}")
    public OAuthDto.PendingView pending(@PathVariable String id) {
        CurrentUser.getIdOrThrow();
        PendingAuthorization p = pendingStore.find(id).orElseThrow(OAuthAuthorizeController::expired);
        URI redirect = URI.create(p.redirectUri());
        return new OAuthDto.PendingView(p.clientName(), Arrays.asList(p.scopes().split(" ")),
                redirect.getHost(), withoutQuery(redirect));
    }

    /** 동의 화면에 보일 주소: scheme://host[:port]/path (쿼리·fragment 제외, 경로는 인코딩된 그대로). */
    private static String withoutQuery(URI uri) {
        return uri.getScheme() + "://" + uri.getRawAuthority() + (uri.getRawPath() == null ? "" : uri.getRawPath());
    }

    @PostMapping("/api/oauth/authorize/decision")
    public OAuthDto.DecisionResponse decide(@RequestBody OAuthDto.DecisionRequest req) {
        Long memberId = CurrentUser.getIdOrThrow();
        if (req.approve() == null) {
            throw ApiException.badRequest("approve 값이 필요합니다.");
        }
        PendingAuthorization p = pendingStore.consume(req.requestId()).orElseThrow(OAuthAuthorizeController::expired);
        if (!req.approve()) {
            return new OAuthDto.DecisionResponse(errorUrl(p.redirectUri(), "access_denied", p.state()));
        }
        String code = codeStore.issue(new AuthorizationGrant(memberId, p.clientId(), p.redirectUri(),
                p.codeChallenge(), p.scopes()));
        Map<String, String> query = new LinkedHashMap<>();
        query.put("code", code);
        if (p.state() != null) {
            query.put("state", p.state());
        }
        return new OAuthDto.DecisionResponse(appendQuery(p.redirectUri(), query));
    }

    private static ApiException expired() {
        return ApiException.notFound("인가 요청이 없거나 만료되었습니다. AI 도구에서 연결을 다시 시도해 주세요.");
    }

    private static boolean isRepeated(MultiValueMap<String, String> params, String name) {
        List<String> values = params.get(name);
        return values != null && values.size() > 1;
    }

    /** 공백 구분 scope 를 지원 범위 순서로 정규화한다. 비었으면 전체, 모르는 값이 있으면 null. */
    private static String normalizeScopes(String scope) {
        if (scope == null || scope.isBlank()) {
            return String.join(" ", OAuthMetadataController.SCOPES);
        }
        Set<String> requested = Arrays.stream(scope.trim().split(" +")).collect(Collectors.toSet());
        if (!OAuthMetadataController.SCOPES.containsAll(requested)) {
            return null;
        }
        return OAuthMetadataController.SCOPES.stream().filter(requested::contains).collect(Collectors.joining(" "));
    }

    private static String errorUrl(String redirectUri, String error, String state) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("error", error);
        if (state != null) {
            query.put("state", state);
        }
        return appendQuery(redirectUri, query);
    }

    /** redirect_uri 의 기존 쿼리는 그대로 두고 값은 엄격하게(예약 문자 전부) 인코딩해 붙인다. */
    private static String appendQuery(String redirectUri, Map<String, String> query) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(redirectUri);
        query.forEach((name, value) -> builder.queryParam(name, UriUtils.encode(value, StandardCharsets.UTF_8)));
        return builder.build(true).toUriString();
    }

    private static ResponseEntity<String> redirect(String url) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }

    private static ResponseEntity<String> invalidClient() {
        return ResponseEntity.badRequest()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(INVALID_CLIENT_HTML);
    }
}
