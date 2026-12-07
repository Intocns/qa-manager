package com.qamanager.mcp.oauth;

import com.qamanager.mcp.McpConnectionService;
import com.qamanager.mcp.McpProperties;
import com.qamanager.mcp.McpTokens;
import com.qamanager.mcp.domain.McpConnection;
import com.qamanager.mcp.domain.McpConnectionRepository;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import com.qamanager.mcp.domain.McpToken;
import com.qamanager.mcp.domain.McpTokenRepository;
import com.qamanager.mcp.domain.McpTokenType;
import com.qamanager.mcp.oauth.AuthorizationCodeStore.AuthorizationGrant;
import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * OAuth 토큰 발급(인가 코드 교환), 리프레시 회전, 폐기.
 *
 * - 토큰 원문은 응답으로만 나가고 DB 에는 SHA-256 hex 만 저장한다. 원문·코드·verifier 는 예외 메시지·로그에 넣지 않는다.
 * - 이미 쓰인 리프레시 토큰이 다시 오면(10초 유예 밖) 연결 전체를 폐기한다.
 * - 폐기 후 OAuthException 을 던져도 폐기는 커밋돼야 하므로 OAuthException 으로는 롤백하지 않는다.
 *   (OAuthException 을 던지는 다른 경로는 모두 상태를 바꾸기 전에 던진다.)
 */
@Service
@Transactional(noRollbackFor = OAuthException.class)
public class OAuthTokenService {

    static final long ACCESS_TTL_SECONDS = 3600;
    /** 회전 직후 같은 리프레시 토큰이 다시 오는 것(네트워크 재시도 등)은 연결을 끊지 않고 거절만 한다. */
    static final long REUSE_GRACE_SECONDS = 10;
    private static final String TOKEN_TYPE = "Bearer";

    private final AuthorizationCodeStore codeStore;
    private final McpOAuthClientRepository clientRepository;
    private final McpConnectionRepository connectionRepository;
    private final McpTokenRepository tokenRepository;
    private final TeamMemberRepository memberRepository;
    private final McpConnectionService connectionService;
    private final McpProperties properties;
    private final Clock clock;

    public OAuthTokenService(AuthorizationCodeStore codeStore, McpOAuthClientRepository clientRepository,
                             McpConnectionRepository connectionRepository, McpTokenRepository tokenRepository,
                             TeamMemberRepository memberRepository, McpConnectionService connectionService,
                             McpProperties properties, Clock clock) {
        this.codeStore = codeStore;
        this.clientRepository = clientRepository;
        this.connectionRepository = connectionRepository;
        this.tokenRepository = tokenRepository;
        this.memberRepository = memberRepository;
        this.connectionService = connectionService;
        this.properties = properties;
        this.clock = clock;
    }

    public OAuthDto.TokenResponse exchangeCode(String clientId, String code, String redirectUri, String codeVerifier) {
        McpOAuthClient client = findClient(clientId);
        // 코드는 검증 실패여도 소비된다(1회용) — verifier 를 바꿔 가며 재시도할 수 없다.
        AuthorizationGrant grant = codeStore.consume(code)
                .orElseThrow(() -> invalidGrant("인가 코드가 없거나 만료되었습니다."));
        if (!client.getClientId().equals(grant.clientId())) {
            throw invalidGrant("인가 코드가 이 클라이언트에 발급되지 않았습니다.");
        }
        if (redirectUri == null || !redirectUri.equals(grant.redirectUri())) {
            throw invalidGrant("redirect_uri 가 인가 요청과 다릅니다.");
        }
        if (!Pkce.verifyS256(codeVerifier, grant.codeChallenge())) {
            throw invalidGrant("code_verifier 가 맞지 않습니다.");
        }
        TeamMember member = activeMember(grant.memberId())
                .orElseThrow(() -> invalidGrant("사용할 수 없는 계정입니다."));

        LocalDateTime now = LocalDateTime.now(clock);
        for (McpConnection old : connectionRepository.findAllByMemberIdAndClientIdAndRevokedAtIsNull(
                member.getId(), client.getId())) {
            revokeConnection(old, now);
        }
        client.markUsed(now);
        McpConnection connection = connectionRepository.save(new McpConnection(member, client, grant.scopes(), now));
        return issueTokens(connection, now);
    }

    public OAuthDto.TokenResponse refresh(String clientId, String refreshToken) {
        McpOAuthClient client = findClient(clientId);
        McpToken token = findToken(refreshToken)
                .filter(t -> t.getType() == McpTokenType.REFRESH)
                .orElseThrow(() -> invalidGrant("리프레시 토큰이 유효하지 않습니다."));
        McpConnection connection = token.getConnection();
        if (!connection.getClient().getId().equals(client.getId())) {
            throw invalidGrant("리프레시 토큰이 이 클라이언트에 발급되지 않았습니다.");
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (token.getUsedAt() != null) {
            if (token.getUsedAt().plusSeconds(REUSE_GRACE_SECONDS).isBefore(now)) {
                revokeConnection(connection, now); // 재사용 감지: 탈취 가능성이 있으므로 연결 전체를 끊는다
            }
            throw invalidGrant("이미 사용된 리프레시 토큰입니다.");
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw invalidGrant("리프레시 토큰이 만료되었습니다.");
        }
        if (connection.getRevokedAt() != null) {
            throw invalidGrant("해제된 연결입니다.");
        }
        if (!connection.isUsable(now, properties.connectionMaxDays())) {
            revokeConnection(connection, now);
            throw invalidGrant("연결 기간이 지났습니다. 다시 연결해 주세요.");
        }
        if (activeMember(connection.getMember().getId())
                .filter(m -> !passwordChangedAfter(m, connection))
                .isEmpty()) {
            revokeConnection(connection, now);
            throw invalidGrant("계정 상태가 바뀌어 연결이 해제되었습니다. 다시 연결해 주세요.");
        }
        // 위 검사는 트랜잭션 스냅샷 기준이므로 최신 행으로 다시 확인한다. 연결 행 → 토큰 행 순서로 잡아
        // 폐기 경로(McpConnectionService.revokeConnection: 연결 UPDATE 를 flush 한 뒤 토큰 벌크 DELETE)와
        // 잠금 순서를 맞춘다(교착 방지). 이 UPDATE 가 폐기 쪽 커밋을 기다렸다면 0 을 받고 새 토큰을 만들지 않는다.
        // 반대로 폐기가 이 커밋 뒤에 오면 폐기의 벌크 DELETE 가 여기서 만든 토큰까지 지운다.
        if (connectionRepository.markUsedIfActive(connection.getId(), now) != 1) {
            throw invalidGrant("해제된 연결입니다.");
        }
        // 조건부 UPDATE 로 사용 표시 — 동시에 온 같은 토큰 요청 중 하나만 통과한다.
        if (tokenRepository.markUsedIfUnused(token.getId(), now) != 1) {
            throw invalidGrant("이미 사용된 리프레시 토큰입니다.");
        }
        tokenRepository.deleteByConnectionIdAndType(connection.getId(), McpTokenType.ACCESS);
        return issueTokens(connection, now);
    }

    /** RFC 7009. 액세스·리프레시 어느 쪽이든 그 연결을 폐기한다. 모르는 토큰은 조용히 무시한다. */
    public void revoke(String token) {
        findToken(token).ifPresent(t -> revokeConnection(t.getConnection(), LocalDateTime.now(clock)));
    }

    private McpOAuthClient findClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw new OAuthException("invalid_client", "client_id 가 필요합니다.");
        }
        return clientRepository.findByClientId(clientId)
                .orElseThrow(() -> new OAuthException("invalid_client", "등록되지 않은 클라이언트입니다."));
    }

    private Optional<McpToken> findToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return tokenRepository.findByTokenHash(McpTokens.sha256Hex(raw));
    }

    /** 탈퇴하지 않았고 임시 비밀번호 상태가 아닌 멤버. */
    private Optional<TeamMember> activeMember(Long memberId) {
        return memberRepository.findByIdAndDeletedAtIsNull(memberId).filter(m -> !m.isPasswordResetRequired());
    }

    private static boolean passwordChangedAfter(TeamMember member, McpConnection connection) {
        return member.getPasswordChangedAt() != null
                && connection.getCreatedAt().isBefore(member.getPasswordChangedAt());
    }

    private void revokeConnection(McpConnection connection, LocalDateTime now) {
        connectionService.revokeConnection(connection, now);
    }

    private OAuthDto.TokenResponse issueTokens(McpConnection connection, LocalDateTime now) {
        String access = McpTokens.generate(McpTokens.ACCESS_PREFIX);
        String refresh = McpTokens.generate(McpTokens.REFRESH_PREFIX);
        tokenRepository.save(new McpToken(connection, McpTokenType.ACCESS, McpTokens.sha256Hex(access),
                now.plusSeconds(ACCESS_TTL_SECONDS), now));
        tokenRepository.save(new McpToken(connection, McpTokenType.REFRESH, McpTokens.sha256Hex(refresh),
                now.plusDays(properties.refreshIdleDays()), now));
        return new OAuthDto.TokenResponse(access, TOKEN_TYPE, ACCESS_TTL_SECONDS, refresh, connection.getScopes());
    }

    private static OAuthException invalidGrant(String description) {
        return new OAuthException("invalid_grant", description);
    }
}
