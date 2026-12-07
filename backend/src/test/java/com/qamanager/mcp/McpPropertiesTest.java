package com.qamanager.mcp;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class McpPropertiesTest {

    @Test
    void 끝_슬래시가_있어도_주소가_한_가지로_나온다() {
        var p = new McpProperties(true, "https://qa.example.com/", "https://qa.example.com/", List.of("claude.ai"), 30, 90);
        assertThat(p.issuer()).isEqualTo("https://qa.example.com");
        assertThat(p.resourceUrl()).isEqualTo("https://qa.example.com/api/mcp");
        assertThat(p.consentUrl("abc")).isEqualTo("https://qa.example.com/oauth/consent?request=abc");
    }

    @Test
    void 끝_슬래시가_없어도_같은_주소가_나온다() {
        var p = new McpProperties(true, "https://qa.example.com", "https://qa.example.com", List.of("claude.ai"), 30, 90);
        assertThat(p.issuer()).isEqualTo("https://qa.example.com");
        assertThat(p.consentUrl("abc")).isEqualTo("https://qa.example.com/oauth/consent?request=abc");
    }
}
