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

    @Test
    void 허용_호스트_설정에서_빠진_호스트는_이미_등록됐어도_일치하지_않는다() {
        RedirectUriPolicy narrowed = new RedirectUriPolicy(new McpProperties(true,
                "http://localhost:8080", "http://localhost:3000", List.of("claude.com"), 30, 90));
        assertThat(narrowed.matches(List.of("https://claude.ai/cb"), "https://claude.ai/cb")).isFalse();
    }
}
