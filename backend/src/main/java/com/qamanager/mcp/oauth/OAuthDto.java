package com.qamanager.mcp.oauth;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** OAuth 엔드포인트 DTO. JSON 필드는 표준(RFC 7591 / 8414 / 9728)대로 snake_case. */
public final class OAuthDto {

    private OAuthDto() {}

    /** RFC 7591 등록 요청. 모르는 필드는 무시한다. */
    public record RegisterRequest(
            @JsonProperty("client_name") String clientName,
            @JsonProperty("redirect_uris") List<String> redirectUris,
            @JsonProperty("grant_types") List<String> grantTypes,
            @JsonProperty("response_types") List<String> responseTypes,
            @JsonProperty("token_endpoint_auth_method") String tokenEndpointAuthMethod,
            @JsonProperty("scope") String scope
    ) {}

    public record RegisterResponse(
            @JsonProperty("client_id") String clientId,
            @JsonProperty("client_name") String clientName,
            @JsonProperty("redirect_uris") List<String> redirectUris,
            @JsonProperty("grant_types") List<String> grantTypes,
            @JsonProperty("response_types") List<String> responseTypes,
            @JsonProperty("token_endpoint_auth_method") String tokenEndpointAuthMethod,
            @JsonProperty("client_id_issued_at") long clientIdIssuedAt
    ) {}

    /** RFC 8414 인가 서버 메타데이터. */
    public record AuthorizationServerMetadata(
            @JsonProperty("issuer") String issuer,
            @JsonProperty("authorization_endpoint") String authorizationEndpoint,
            @JsonProperty("token_endpoint") String tokenEndpoint,
            @JsonProperty("registration_endpoint") String registrationEndpoint,
            @JsonProperty("revocation_endpoint") String revocationEndpoint,
            @JsonProperty("scopes_supported") List<String> scopesSupported,
            @JsonProperty("response_types_supported") List<String> responseTypesSupported,
            @JsonProperty("grant_types_supported") List<String> grantTypesSupported,
            @JsonProperty("code_challenge_methods_supported") List<String> codeChallengeMethodsSupported,
            @JsonProperty("token_endpoint_auth_methods_supported") List<String> tokenEndpointAuthMethodsSupported,
            @JsonProperty("revocation_endpoint_auth_methods_supported") List<String> revocationEndpointAuthMethodsSupported
    ) {}

    /** RFC 9728 보호 자원 메타데이터. */
    public record ProtectedResourceMetadata(
            @JsonProperty("resource") String resource,
            @JsonProperty("authorization_servers") List<String> authorizationServers,
            @JsonProperty("scopes_supported") List<String> scopesSupported,
            @JsonProperty("bearer_methods_supported") List<String> bearerMethodsSupported
    ) {}

    /** RFC 6749 §5.2 오류 응답. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ErrorResponse(
            @JsonProperty("error") String error,
            @JsonProperty("error_description") String errorDescription
    ) {}

    /** RFC 6749 §5.1 토큰 응답. */
    public record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") long expiresIn,
            @JsonProperty("refresh_token") String refreshToken,
            @JsonProperty("scope") String scope
    ) {}

    /** 동의 화면 표시 정보. redirectHost 는 redirect_uri 의 호스트만. */
    public record PendingView(String clientName, List<String> scopes, String redirectHost, String redirectUri) {}

    /** 동의 결정. approve 가 없으면 400. */
    public record DecisionRequest(String requestId, Boolean approve) {}

    /** 프론트가 이동할 주소(redirect_uri 에 code·state 또는 error·state 를 붙인 것). */
    public record DecisionResponse(String redirectUrl) {}
}
