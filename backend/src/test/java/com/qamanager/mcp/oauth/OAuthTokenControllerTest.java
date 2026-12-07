package com.qamanager.mcp.oauth;

import com.qamanager.auth.otp.ClientIpResolver;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.McpRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OAuthTokenControllerTest {

    private final OAuthDto.TokenResponse tokens =
            new OAuthDto.TokenResponse("qam_at_a", "Bearer", 3600, "qam_rt_r", "qa:read");
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private OAuthTokenService service;
    private McpRateLimiter rateLimiter;
    private OAuthTokenController controller;

    @BeforeEach
    void setUp() {
        service = mock(OAuthTokenService.class);
        rateLimiter = mock(McpRateLimiter.class);
        when(rateLimiter.tryAcquire(anyString(), anyString(), anyInt(), any(Duration.class))).thenReturn(true);
        ClientIpResolver ipResolver = mock(ClientIpResolver.class);
        when(ipResolver.resolve(any())).thenReturn("1.2.3.4");
        controller = new OAuthTokenController(service, rateLimiter, ipResolver);
    }

    private static MultiValueMap<String, String> form(String... kv) {
        MultiValueMap<String, String> m = new LinkedMultiValueMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.add(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static void assertNoStore(ResponseEntity<?> res) {
        assertThat(res.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(res.getHeaders().getPragma()).isEqualTo("no-cache");
    }

    @Test
    void authorization_code_는_코드_교환으로_보내고_no_store_로_응답한다() {
        when(service.exchangeCode("c", "code", "https://claude.ai/cb", "v")).thenReturn(tokens);

        ResponseEntity<OAuthDto.TokenResponse> res = controller.token(form("grant_type", "authorization_code",
                "client_id", "c", "code", "code", "redirect_uri", "https://claude.ai/cb", "code_verifier", "v"), request);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody()).isSameAs(tokens);
        assertNoStore(res);
        verify(rateLimiter).tryAcquire(eq("token"), eq("1.2.3.4"), eq(60), eq(Duration.ofMinutes(1)));
    }

    @Test
    void refresh_token_은_리프레시로_보낸다() {
        when(service.refresh("c", "qam_rt_x")).thenReturn(tokens);

        ResponseEntity<OAuthDto.TokenResponse> res = controller.token(
                form("grant_type", "refresh_token", "client_id", "c", "refresh_token", "qam_rt_x"), request);

        assertThat(res.getBody()).isSameAs(tokens);
        assertNoStore(res);
    }

    @Test
    void 지원하지_않는_grant_type_은_unsupported_grant_type() {
        assertThatThrownBy(() -> controller.token(form("grant_type", "client_credentials", "client_id", "c"), request))
                .isInstanceOf(OAuthException.class).extracting("error").isEqualTo("unsupported_grant_type");
        assertThatThrownBy(() -> controller.token(form("client_id", "c"), request))
                .isInstanceOf(OAuthException.class).extracting("error").isEqualTo("invalid_request");
        verifyNoInteractions(service);
    }

    @Test
    void 같은_파라미터가_두_번_오면_invalid_request() {
        MultiValueMap<String, String> f = form("grant_type", "refresh_token", "client_id", "c",
                "refresh_token", "qam_rt_x", "refresh_token", "qam_rt_y");
        assertThatThrownBy(() -> controller.token(f, request))
                .isInstanceOf(OAuthException.class).extracting("error").isEqualTo("invalid_request");
        verifyNoInteractions(service);
    }

    @Test
    void 속도_제한을_넘으면_429() {
        when(rateLimiter.tryAcquire(anyString(), anyString(), anyInt(), any(Duration.class))).thenReturn(false);

        assertThatThrownBy(() -> controller.token(form("grant_type", "refresh_token"), request))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        verifyNoInteractions(service);
    }

    @Test
    void 폐기도_IP_당_분당_60회로_제한하고_넘으면_429() {
        controller.revoke(form("token", "qam_rt_x"), request);
        verify(rateLimiter).tryAcquire(eq("revoke"), eq("1.2.3.4"), eq(60), eq(Duration.ofMinutes(1)));

        when(rateLimiter.tryAcquire(eq("revoke"), anyString(), anyInt(), any(Duration.class))).thenReturn(false);
        assertThatThrownBy(() -> controller.revoke(form("token", "qam_rt_y"), request))
                .isInstanceOf(ApiException.class)
                .extracting("status").isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        verify(service, org.mockito.Mockito.never()).revoke("qam_rt_y");
    }

    @Test
    void 폐기는_모르는_토큰이어도_항상_200() {
        ResponseEntity<Void> res = controller.revoke(form("token", "qam_rt_unknown"), request);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertNoStore(res);
        verify(service).revoke("qam_rt_unknown");

        assertThat(controller.revoke(form(), request).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void 쿼리스트링으로_값이_오면_invalid_request_이고_처리하지_않는다() {
        request.setQueryString("refresh_token=qam_rt_x");
        assertThatThrownBy(() -> controller.token(
                form("grant_type", "refresh_token", "client_id", "c", "refresh_token", "qam_rt_x"), request))
                .isInstanceOf(OAuthException.class).extracting("error").isEqualTo("invalid_request");

        request.setQueryString("token=qam_rt_x");
        assertThatThrownBy(() -> controller.revoke(form("token", "qam_rt_x"), request))
                .isInstanceOf(OAuthException.class).extracting("error").isEqualTo("invalid_request");
        verifyNoInteractions(service);
    }
}
