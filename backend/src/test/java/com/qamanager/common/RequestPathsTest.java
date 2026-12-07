package com.qamanager.common;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class RequestPathsTest {

    @Test
    void 원본_URI_가_아니라_servletPath_와_pathInfo_를_이어_붙인다() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/%6Dcp");
        req.setServletPath("/api/mcp");
        assertThat(RequestPaths.decodedPath(req)).isEqualTo("/api/mcp");

        req.setServletPath("/api");
        req.setPathInfo("/oauth/token");
        assertThat(RequestPaths.decodedPath(req)).isEqualTo("/api/oauth/token");
    }

    @Test
    void 비어_있으면_빈_문자열() {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setServletPath(null);
        assertThat(RequestPaths.decodedPath(req)).isEmpty();
    }
}
