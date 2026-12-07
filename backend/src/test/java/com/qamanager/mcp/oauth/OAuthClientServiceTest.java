package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OAuthClientServiceTest {

    private McpOAuthClientRepository repository;
    private OAuthClientService service;

    @BeforeEach
    void setUp() {
        repository = mock(McpOAuthClientRepository.class);
        when(repository.save(any(McpOAuthClient.class))).thenAnswer(inv -> inv.getArgument(0));
        RedirectUriPolicy policy = new RedirectUriPolicy(new McpProperties(true,
                "http://localhost:8080", "http://localhost:3000", List.of("claude.ai", "claude.com"), 30, 90));
        service = new OAuthClientService(repository, policy);
    }

    private static OAuthDto.RegisterRequest request(String name, List<String> uris) {
        return new OAuthDto.RegisterRequest(name, uris, null, null, null, null);
    }

    private McpOAuthClient saved() {
        ArgumentCaptor<McpOAuthClient> cap = ArgumentCaptor.forClass(McpOAuthClient.class);
        verify(repository).save(cap.capture());
        return cap.getValue();
    }

    @Test
    void 등록하면_난수_client_id_가_발급되고_저장된다() {
        var res = service.register(new OAuthDto.RegisterRequest("Claude",
                List.of("https://claude.ai/api/mcp/auth_callback", "http://localhost:5555/callback"),
                List.of("authorization_code", "refresh_token"), List.of("code"), "none", "qa:read qa:write"));

        McpOAuthClient client = saved();
        assertThat(res.clientId()).hasSize(43).doesNotContain("=", "+", "/").isEqualTo(client.getClientId());
        assertThat(client.getClientName()).isEqualTo("Claude");
        assertThat(client.getRedirectUris())
                .containsExactly("https://claude.ai/api/mcp/auth_callback", "http://localhost:5555/callback");
        assertThat(res.clientName()).isEqualTo("Claude");
        assertThat(res.redirectUris()).isEqualTo(client.getRedirectUris());
        assertThat(res.grantTypes()).containsExactly("authorization_code", "refresh_token");
        assertThat(res.responseTypes()).containsExactly("code");
        assertThat(res.tokenEndpointAuthMethod()).isEqualTo("none");
        assertThat(res.clientIdIssuedAt()).isPositive();

        var other = service.register(request("Claude", List.of("https://claude.ai/cb")));
        assertThat(other.clientId()).isNotEqualTo(res.clientId());
    }

    @Test
    void redirect_uri_가_하나라도_허용되지_않으면_invalid_redirect_uri() {
        assertThatThrownBy(() -> service.register(request("t",
                List.of("https://claude.ai/cb", "https://evil.example.com/cb"))))
                .isInstanceOf(OAuthException.class)
                .extracting("error").isEqualTo("invalid_redirect_uri");
        verify(repository, never()).save(any());
    }

    @Test
    void 목록에_null_원소가_있으면_500_이_아니라_invalid_client_metadata() {
        List<String> nullOnly = Collections.singletonList(null);
        List<String> mixed = java.util.Arrays.asList("authorization_code", null);
        List<OAuthDto.RegisterRequest> cases = List.of(
                new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"), nullOnly, null, null, null),
                new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"), mixed, null, null, null),
                new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"), null, nullOnly, null, null),
                new OAuthDto.RegisterRequest("t", nullOnly, null, null, null, null),
                new OAuthDto.RegisterRequest("t", java.util.Arrays.asList("https://claude.ai/cb", null),
                        null, null, null, null));
        for (OAuthDto.RegisterRequest req : cases) {
            assertThatThrownBy(() -> service.register(req))
                    .as(req.toString())
                    .isInstanceOf(OAuthException.class)
                    .extracting("error").isEqualTo("invalid_client_metadata");
        }
        verify(repository, never()).save(any());
    }

    @Test
    void 기본_허용_목록이면_Claude_콜백은_등록되고_같은_호스트의_다른_경로는_거부된다() {
        service = new OAuthClientService(repository, new RedirectUriPolicy(new McpProperties(true,
                "http://localhost:8080", "http://localhost:3000",
                List.of("claude.ai/api/mcp/auth_callback", "claude.com/api/mcp/auth_callback"), 30, 90)));
        assertThat(service.register(request("Claude", List.of("https://claude.ai/api/mcp/auth_callback"))).clientId())
                .isNotBlank();
        assertThatThrownBy(() -> service.register(request("Claude", List.of("https://claude.ai/evil"))))
                .isInstanceOf(OAuthException.class)
                .extracting("error").isEqualTo("invalid_redirect_uri");
    }

    @Test
    void redirect_uris_가_비었거나_5개를_넘으면_invalid_redirect_uri() {
        for (List<String> uris : java.util.Arrays.asList(null, List.<String>of(), List.of(
                "http://localhost:1/a", "http://localhost:1/b", "http://localhost:1/c",
                "http://localhost:1/d", "http://localhost:1/e", "http://localhost:1/f"))) {
            assertThatThrownBy(() -> service.register(request("t", uris)))
                    .as(String.valueOf(uris))
                    .isInstanceOf(OAuthException.class)
                    .extracting("error").isEqualTo("invalid_redirect_uri");
        }
        verify(repository, never()).save(any());
    }

    @Test
    void client_name_이_없으면_Unknown_client_로_100자를_넘으면_잘라서_저장() {
        service.register(request("   ", List.of("https://claude.ai/cb")));
        assertThat(saved().getClientName()).isEqualTo("Unknown client");

        setUp();
        service.register(request("가".repeat(150), List.of("https://claude.ai/cb")));
        assertThat(saved().getClientName()).isEqualTo("가".repeat(100));

        setUp();
        var res = service.register(request(null, List.of("https://claude.ai/cb")));
        assertThat(res.clientName()).isEqualTo("Unknown client");
    }

    @Test
    void 공개_클라이언트가_아닌_인증방식을_요구하면_invalid_client_metadata() {
        assertThatThrownBy(() -> service.register(new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"),
                null, null, "client_secret_basic", null)))
                .isInstanceOf(OAuthException.class)
                .extracting("error").isEqualTo("invalid_client_metadata");
        verify(repository, never()).save(any());
    }

    @Test
    void 지원하지_않는_grant_type_이나_response_type_은_invalid_client_metadata() {
        assertThatThrownBy(() -> service.register(new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"),
                List.of("client_credentials"), null, null, null)))
                .isInstanceOf(OAuthException.class)
                .extracting("error").isEqualTo("invalid_client_metadata");
        assertThatThrownBy(() -> service.register(new OAuthDto.RegisterRequest("t", List.of("https://claude.ai/cb"),
                null, List.of("token"), null, null)))
                .isInstanceOf(OAuthException.class)
                .extracting("error").isEqualTo("invalid_client_metadata");
        verify(repository, never()).save(any());
    }
}
