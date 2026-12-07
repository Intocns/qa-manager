package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpProperties;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RedirectUriPolicyTest {

    private final RedirectUriPolicy policy = new RedirectUriPolicy(new McpProperties(true,
            "http://localhost:8080", "http://localhost:3000", List.of("claude.ai", "claude.com"), 30, 90));

    @Test
    void 허용_호스트의_https_와_loopback_만_등록할_수_있다() {
        assertThat(policy.isRegistrable("https://claude.ai/api/mcp/auth_callback")).isTrue();
        assertThat(policy.isRegistrable("https://CLAUDE.AI/cb")).isTrue();
        assertThat(policy.isRegistrable("http://localhost:53124/callback")).isTrue();
        assertThat(policy.isRegistrable("http://127.0.0.1/callback")).isTrue();
        for (String bad : List.of("http://claude.ai/cb", "https://evil.example.com/cb", "https://claude.ai.evil.example.com/cb",
                "https://sub.claude.ai/cb", "https://user@claude.ai/cb", "https://claude.ai/cb#frag",
                "http://localhost.evil.com/cb", "javascript:alert(1)", "claude://cb", "", "not a uri"))
            assertThat(policy.isRegistrable(bad)).as(bad).isFalse();
    }

    @Test
    void 파서_차이를_노린_주소와_https_기본_포트_외의_포트는_거부한다() {
        for (String bad : Arrays.asList(null, "https://claude.ai:8443/cb", "https://claude.ai./cb",
                "https://claude.ai\\@evil.example.com/cb", "https://evil.example.com\\@claude.ai/cb",
                "https://claude%2eai/cb", "https://:@claude.ai/cb", "https:claude.ai/cb", "//claude.ai/cb",
                "/cb", "https://claude.ai/cb#", "http://localhost@evil.example.com/cb",
                "http://[::1]/cb", "ftp://localhost/cb", "https://localhost/cb",
                "https://claude.ai/" + "a".repeat(2100)))
            assertThat(policy.isRegistrable(bad)).as(String.valueOf(bad)).isFalse();
        assertThat(policy.isRegistrable("https://claude.ai:443/cb")).isTrue();
        assertThat(policy.isRegistrable("https://claude.com/cb?x=1")).isTrue();
    }

    @Test
    void 인가_요청의_redirect_uri_는_등록값과_완전히_같아야_하고_loopback_만_포트가_달라도_된다() {
        assertThat(policy.matches(List.of("https://claude.ai/cb"), "https://claude.ai/cb")).isTrue();
        assertThat(policy.matches(List.of("https://claude.ai/cb"), "https://claude.ai/cb/")).isFalse();
        assertThat(policy.matches(List.of("https://claude.ai/cb"), "https://claude.ai/cb?x=1")).isFalse();
        assertThat(policy.matches(List.of("http://localhost:1111/callback"), "http://localhost:2222/callback")).isTrue();
        assertThat(policy.matches(List.of("http://localhost:1111/callback"), "http://localhost:2222/other")).isFalse();
        assertThat(policy.matches(List.of("http://localhost:1111/callback"), "http://127.0.0.1:1111/callback")).isFalse();
    }

    @Test
    void loopback_포트_예외는_다른_부분까지_느슨하게_하지_않는다() {
        List<String> registered = List.of("http://localhost:1111/callback");
        assertThat(policy.matches(registered, "http://localhost/callback")).isTrue();
        assertThat(policy.matches(registered, "http://localhost:2222/callback?x=1")).isFalse();
        assertThat(policy.matches(registered, "http://user@localhost:2222/callback")).isFalse();
        assertThat(policy.matches(registered, "http://localhost:2222/callback#f")).isFalse();
        assertThat(policy.matches(registered, "https://localhost:2222/callback")).isFalse();
        assertThat(policy.matches(registered, "http://LOCALHOST:2222/callback")).isFalse();
        assertThat(policy.matches(registered, null)).isFalse();
        assertThat(policy.matches(List.of("https://claude.ai/cb"), "https://claude.ai:8443/cb")).isFalse();
    }

    private static RedirectUriPolicy policyOf(List<String> entries) {
        return new RedirectUriPolicy(new McpProperties(true,
                "http://localhost:8080", "http://localhost:3000", entries, 30, 90));
    }

    /** application.yml 기본값과 같은 설정 — Claude 콜백 주소 두 개만. */
    private final RedirectUriPolicy defaults = policyOf(
            List.of("claude.ai/api/mcp/auth_callback", "claude.com/api/mcp/auth_callback"));

    @Test
    void 기본_설정은_Claude_콜백_주소와_loopback_만_등록할_수_있다() {
        for (String ok : List.of("https://claude.ai/api/mcp/auth_callback", "https://claude.com/api/mcp/auth_callback",
                "https://CLAUDE.AI/api/mcp/auth_callback", "https://claude.ai:443/api/mcp/auth_callback",
                "http://localhost:9999/callback", "http://127.0.0.1/cb"))
            assertThat(defaults.isRegistrable(ok)).as(ok).isTrue();
        for (String bad : List.of("https://claude.ai/evil", "https://claude.ai/", "https://claude.ai",
                "https://claude.com/api/mcp/other", "https://sub.claude.ai/api/mcp/auth_callback",
                "https://claude.ai/api/mcp/auth_callback?x=1", "http://claude.ai/api/mcp/auth_callback"))
            assertThat(defaults.isRegistrable(bad)).as(bad).isFalse();
    }

    @Test
    void 경로_항목은_경로가_정확히_같아야_하고_접두사_점_인코딩_변형은_거부한다() {
        for (String bad : List.of("https://claude.ai/api/mcp/auth_callback/../x",
                "https://claude.ai/api/mcp/auth_callbackX", "https://claude.ai/api/mcp/auth_callback/",
                "https://claude.ai/api/mcp/auth_callback/x", "https://claude.ai/api/mcp/./auth_callback",
                "https://claude.ai/api/mcp/%61uth_callback", "https://claude.ai/api/mcp/auth_callback%2F..%2Fx",
                "https://claude.ai/api/mcp/auth_callback%2e", "https://claude.ai/api%2Fmcp/auth_callback",
                "https://claude.ai/API/MCP/AUTH_CALLBACK", "https://claude.ai//api/mcp/auth_callback"))
            assertThat(defaults.isRegistrable(bad)).as(bad).isFalse();
    }

    @Test
    void 호스트만_적은_항목은_그_호스트의_모든_경로를_허용한다() {
        RedirectUriPolicy mixed = policyOf(List.of("claude.ai", "claude.com/api/mcp/auth_callback"));
        assertThat(mixed.isRegistrable("https://claude.ai/any/path?x=1")).isTrue();
        assertThat(mixed.isRegistrable("https://claude.com/api/mcp/auth_callback")).isTrue();
        assertThat(mixed.isRegistrable("https://claude.com/other")).isFalse();
    }

    @Test
    void 인가_시점에도_경로_규칙을_다시_적용한다() {
        assertThat(defaults.matches(List.of("https://claude.ai/api/mcp/auth_callback"),
                "https://claude.ai/api/mcp/auth_callback")).isTrue();
        // 예전 호스트 단위 규칙으로 등록된 다른 경로는 더는 일치하지 않는다
        assertThat(defaults.matches(List.of("https://claude.ai/evil"), "https://claude.ai/evil")).isFalse();
    }

    @Test
    void ASCII_가_아닌_주소는_거부한다() {
        for (String bad : List.of("https://claude.ai/콜백", "https://claude.ai/cb?x=가", "http://localhost/콜백",
                "http://localhost:1234/cb?name=é"))
            assertThat(policy.isRegistrable(bad)).as(bad).isFalse();
        assertThat(policy.isRegistrable("https://claude.ai/%EC%BD%9C%EB%B0%B1")).isTrue();
    }

    @Test
    void 쿼리에_code_state_error_error_description_이_이미_있으면_거부한다() {
        for (String bad : List.of("https://claude.ai/cb?code=1", "https://claude.ai/cb?x=1&state=s",
                "https://claude.ai/cb?error=e", "https://claude.ai/cb?error_description=d", "https://claude.ai/cb?code",
                "https://claude.ai/cb?%63ode=1", "http://localhost:1234/cb?state=", "http://localhost/cb?a=1&&error"))
            assertThat(policy.isRegistrable(bad)).as(bad).isFalse();
        for (String ok : List.of("https://claude.ai/cb?x=1", "https://claude.ai/cb?codes=1&x=state",
                "http://localhost:1234/cb?error_uri=1"))
            assertThat(policy.isRegistrable(ok)).as(ok).isTrue();
    }

    @Test
    void 허용_호스트_설정에서_빠진_호스트는_이미_등록됐어도_일치하지_않는다() {
        RedirectUriPolicy narrowed = new RedirectUriPolicy(new McpProperties(true,
                "http://localhost:8080", "http://localhost:3000", List.of("claude.com"), 30, 90));
        assertThat(narrowed.matches(List.of("https://claude.ai/cb"), "https://claude.ai/cb")).isFalse();
    }
}
