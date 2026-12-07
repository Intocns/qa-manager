package com.qamanager.mcp.oauth;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpRateLimiter;
import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import com.qamanager.mcp.oauth.AuthorizationCodeStore.AuthorizationGrant;
import com.qamanager.mcp.oauth.PendingAuthorizationStore.PendingAuthorization;
import com.qamanager.member.AccountRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OAuthAuthorizeControllerTest {

    private static final String CLIENT_ID = "client-abc";
    private static final String REDIRECT = "https://claude.ai/api/mcp/auth_callback";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    private final McpProperties properties = new McpProperties(true, "https://qa.example.com/",
            "http://localhost:3000", List.of("claude.ai/api/mcp/auth_callback", "claude.com/api/mcp/auth_callback"), 30, 90);
    private final FakeRedis redis = new FakeRedis();
    private final PendingAuthorizationStore pendingStore = new PendingAuthorizationStore(redis.template);
    private final AuthorizationCodeStore codeStore = new AuthorizationCodeStore(redis.template);
    private McpRateLimiter rateLimiter;
    private OAuthAuthorizeController controller;

    @BeforeEach
    void setUp() {
        McpOAuthClientRepository repository = mock(McpOAuthClientRepository.class);
        when(repository.findByClientId(anyString())).thenReturn(Optional.empty());
        when(repository.findByClientId(CLIENT_ID)).thenReturn(Optional.of(new McpOAuthClient(CLIENT_ID, "Claude",
                List.of(REDIRECT, "http://localhost:9999/callback?x=1"), LocalDateTime.now())));
        rateLimiter = mock(McpRateLimiter.class);
        when(rateLimiter.tryAcquire(anyString(), anyString(), anyInt(), any(Duration.class))).thenReturn(true);
        ClientIpResolver ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn("1.2.3.4");
        controller = new OAuthAuthorizeController(repository, new RedirectUriPolicy(properties), properties,
                pendingStore, codeStore, rateLimiter, ipResolver);
    }

    private ResponseEntity<String> authorize(MultiValueMap<String, String> params) {
        return controller.authorize(params, new MockHttpServletRequest());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void login(long memberId) {
        AuthPrincipal p = new AuthPrincipal(memberId, "user", "hash", "User", AccountRole.MEMBER, false);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private static MultiValueMap<String, String> valid() {
        MultiValueMap<String, String> p = new LinkedMultiValueMap<>();
        p.add("response_type", "code");
        p.add("client_id", CLIENT_ID);
        p.add("redirect_uri", REDIRECT);
        p.add("code_challenge", CHALLENGE);
        p.add("code_challenge_method", "S256");
        p.add("state", "st-1");
        p.add("scope", "qa:read");
        p.add("resource", "https://qa.example.com/api/mcp");
        return p;
    }

    private static MultiValueMap<String, String> with(String key, String value) {
        MultiValueMap<String, String> p = valid();
        if (value == null) {
            p.remove(key);
        } else {
            p.set(key, value);
        }
        return p;
    }

    private static UriComponents location(ResponseEntity<String> res) {
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        return UriComponentsBuilder.fromUri(res.getHeaders().getLocation()).build();
    }

    private static String requestIdOf(ResponseEntity<String> res) {
        return location(res).getQueryParams().getFirst("request");
    }

    private void assertRedirectError(MultiValueMap<String, String> params, String error) {
        UriComponents loc = location(authorize(params));
        assertThat(loc.toUriString()).startsWith(REDIRECT + "?");
        assertThat(loc.getQueryParams().getFirst("error")).isEqualTo(error);
        assertThat(loc.getQueryParams().getFirst("state")).isEqualTo("st-1");
        assertThat(loc.getQueryParams()).doesNotContainKey("code");
        assertThat(redis.backing).as("오류면 아무것도 저장하지 않는다").isEmpty();
    }

    @Test
    void 올바른_요청이면_동의_화면으로_302() {
        ResponseEntity<String> res = authorize(valid());

        String id = requestIdOf(res);
        assertThat(res.getHeaders().getLocation()).hasToString(properties.consentUrl(id));
        assertThat(pendingStore.find(id)).contains(
                new PendingAuthorization(CLIENT_ID, "Claude", REDIRECT, "st-1", CHALLENGE, "qa:read"));
    }

    @Test
    void 인가_요청은_IP_당_분당_30회로_제한하고_넘으면_저장하지_않고_429() {
        authorize(valid());
        verify(rateLimiter).tryAcquire(eq("authorize"), eq("1.2.3.4"), eq(30), eq(Duration.ofMinutes(1)));
        redis.backing.clear();

        when(rateLimiter.tryAcquire(eq("authorize"), anyString(), anyInt(), any(Duration.class))).thenReturn(false);
        assertThatThrownBy(() -> authorize(valid()))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(redis.backing).as("한도를 넘으면 인가 요청을 저장하지 않는다").isEmpty();
    }

    @Test
    void 모르는_client_id_나_다른_redirect_uri_면_리다이렉트하지_않고_400() {
        List<MultiValueMap<String, String>> cases = List.of(
                with("client_id", "unknown<script>"),
                with("client_id", null),
                with("redirect_uri", "https://claude.ai/other"),
                with("redirect_uri", "https://evil.example.com/cb"),
                with("redirect_uri", null));
        for (MultiValueMap<String, String> params : cases) {
            ResponseEntity<String> res = authorize(params);
            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(res.getHeaders().getLocation()).isNull();
            assertThat(res.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType("text/html;charset=UTF-8"));
            assertThat(res.getBody()).doesNotContain("<script>", "unknown", "evil", "claude.ai");
        }
        MultiValueMap<String, String> dup = valid();
        dup.add("client_id", CLIENT_ID);
        assertThat(authorize(dup).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(redis.backing).isEmpty();
    }

    @Test
    void loopback_은_포트가_달라도_요청한_주소로_보낸다() {
        String requested = "http://localhost:51234/callback?x=1";
        String id = requestIdOf(authorize(with("redirect_uri", requested)));
        assertThat(pendingStore.find(id)).get().extracting(PendingAuthorization::redirectUri).isEqualTo(requested);
    }

    @Test
    void S256_이_아니거나_code_challenge_가_없으면_redirect_uri_로_invalid_request() {
        assertRedirectError(with("code_challenge_method", "plain"), "invalid_request");
        assertRedirectError(with("code_challenge_method", null), "invalid_request");
        assertRedirectError(with("code_challenge", null), "invalid_request");
        assertRedirectError(with("code_challenge", "short"), "invalid_request");
        assertRedirectError(with("code_challenge", "a".repeat(129)), "invalid_request");
        assertRedirectError(with("code_challenge", "a".repeat(42) + "="), "invalid_request");
        MultiValueMap<String, String> dup = valid();
        dup.add("scope", "qa:write");
        assertRedirectError(dup, "invalid_request");
    }

    @Test
    void 너무_긴_state_는_invalid_request_이고_되돌려_보내지_않는다() {
        UriComponents loc = location(authorize(with("state", "s".repeat(501))));
        assertThat(loc.getQueryParams().getFirst("error")).isEqualTo("invalid_request");
        assertThat(loc.getQueryParams()).doesNotContainKey("state");
        assertThat(redis.backing).isEmpty();
        // 500자는 허용
        assertThat(requestIdOf(authorize(with("state", "s".repeat(500))))).isNotBlank();
    }

    @Test
    void state_가_없으면_리다이렉트에서도_뺀다() {
        MultiValueMap<String, String> params = with("state", null);
        params.set("response_type", "token");
        UriComponents loc = location(authorize(params));
        assertThat(loc.getQueryParams().getFirst("error")).isEqualTo("unsupported_response_type");
        assertThat(loc.getQueryParams()).doesNotContainKey("state");
    }

    @Test
    void response_type_이_code_가_아니면_unsupported_response_type() {
        assertRedirectError(with("response_type", "token"), "unsupported_response_type");
        assertRedirectError(with("response_type", null), "unsupported_response_type");
    }

    @Test
    void resource_가_있는데_MCP_주소와_다르면_invalid_target() {
        assertRedirectError(with("resource", "https://qa.example.com/api/other"), "invalid_target");
        assertThat(requestIdOf(authorize(with("resource", null)))).isNotBlank();
    }

    @Test
    void 지원하지_않는_scope_가_섞이면_invalid_scope_이고_scope_가_없으면_둘_다() {
        assertRedirectError(with("scope", "qa:read admin"), "invalid_scope");

        String none = requestIdOf(authorize(with("scope", null)));
        assertThat(pendingStore.find(none)).get().extracting(PendingAuthorization::scopes).isEqualTo("qa:read qa:write");
        String blank = requestIdOf(authorize(with("scope", "  ")));
        assertThat(pendingStore.find(blank)).get().extracting(PendingAuthorization::scopes).isEqualTo("qa:read qa:write");
        String both = requestIdOf(authorize(with("scope", "qa:write  qa:read qa:write")));
        assertThat(pendingStore.find(both)).get().extracting(PendingAuthorization::scopes).isEqualTo("qa:read qa:write");
    }

    @Test
    void pending_조회는_클라이언트_이름_범위_리다이렉트_호스트와_쿼리_뺀_주소를_준다() {
        login(7L);
        String id = requestIdOf(authorize(with("scope", null)));
        assertThat(controller.pending(id)).isEqualTo(new OAuthDto.PendingView("Claude", List.of("qa:read", "qa:write"),
                "claude.ai", "https://claude.ai/api/mcp/auth_callback"));

        String loopback = requestIdOf(authorize(with("redirect_uri", "http://localhost:51234/callback?x=1")));
        assertThat(controller.pending(loopback).redirectUri()).isEqualTo("http://localhost:51234/callback");
        assertThat(pendingStore.find(id)).as("조회만으로는 소비되지 않는다").isPresent();
    }

    @Test
    void 허용하면_code_와_state_가_붙은_주소를_돌려주고_요청은_소비된다() {
        login(7L);
        String requested = "http://localhost:51234/callback?x=1";
        MultiValueMap<String, String> params = with("redirect_uri", requested);
        params.set("state", "a b&c=d+e%");
        String id = requestIdOf(authorize(params));

        OAuthDto.DecisionResponse res = controller.decide(new OAuthDto.DecisionRequest(id, true));

        UriComponents loc = UriComponentsBuilder.fromUriString(res.redirectUrl()).build();
        assertThat(res.redirectUrl()).startsWith("http://localhost:51234/callback?x=1&code=");
        assertThat(loc.getQueryParams().getFirst("state")).isEqualTo("a%20b%26c%3Dd%2Be%25");
        String code = loc.getQueryParams().getFirst("code");
        assertThat(pendingStore.find(id)).isEmpty();
        assertThat(codeStore.consume(code)).contains(
                new AuthorizationGrant(7L, CLIENT_ID, requested, CHALLENGE, "qa:read"));
        assertThatThrownBy(() -> controller.decide(new OAuthDto.DecisionRequest(id, true)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void 거부하면_access_denied_와_state_를_돌려준다() {
        login(7L);
        String id = requestIdOf(authorize(valid()));

        OAuthDto.DecisionResponse res = controller.decide(new OAuthDto.DecisionRequest(id, false));

        assertThat(res.redirectUrl()).isEqualTo(REDIRECT + "?error=access_denied&state=st-1");
        assertThat(pendingStore.find(id)).isEmpty();
        assertThat(redis.backing).as("코드를 만들지 않는다").isEmpty();
    }

    @Test
    void approve_가_없으면_요청을_소비하지_않고_400() {
        login(7L);
        String id = requestIdOf(authorize(valid()));
        assertThatThrownBy(() -> controller.decide(new OAuthDto.DecisionRequest(id, null)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pendingStore.find(id)).isPresent();
    }

    @Test
    void 로그인하지_않으면_decision_은_요청을_소비하지_않는다() {
        String id = requestIdOf(authorize(valid()));
        assertThatThrownBy(() -> controller.decide(new OAuthDto.DecisionRequest(id, true)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(pendingStore.find(id)).isPresent();
    }

    @Test
    void 만료된_요청_id_면_pending_조회와_decision_모두_404() {
        login(7L);
        for (String id : new String[]{"expired-id", null}) {
            assertThatThrownBy(() -> controller.pending(id))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            assertThatThrownBy(() -> controller.decide(new OAuthDto.DecisionRequest(id, true)))
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        }
    }
}
