package com.qamanager.mcp;

import com.qamanager.auth.AuthPrincipal;
import com.qamanager.common.ApiException;
import com.qamanager.mcp.domain.McpConnection;
import com.qamanager.mcp.domain.McpConnectionRepository;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import com.qamanager.mcp.domain.McpToken;
import com.qamanager.mcp.domain.McpTokenRepository;
import com.qamanager.mcp.domain.McpTokenType;
import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * MCP 연결: /api/mcp 액세스 토큰 인증, 설정 페이지의 연결 목록·해제, 매일 정리.
 * 토큰 원문은 해시 계산에만 쓰고 로그·예외 메시지에 넣지 않는다.
 */
@Service
public class McpConnectionService {

    private static final Logger log = LoggerFactory.getLogger(McpConnectionService.class);

    /** 이 기간 동안 연결이 한 건도 생기지 않은 동적 등록 클라이언트는 정리한다. */
    static final int UNUSED_CLIENT_DAYS = 30;

    private final McpConnectionRepository connectionRepository;
    private final McpTokenRepository tokenRepository;
    private final McpOAuthClientRepository clientRepository;
    private final TeamMemberRepository memberRepository;
    private final McpProperties properties;
    private final Clock clock;

    public McpConnectionService(McpConnectionRepository connectionRepository, McpTokenRepository tokenRepository,
                                McpOAuthClientRepository clientRepository, TeamMemberRepository memberRepository,
                                McpProperties properties, Clock clock) {
        this.connectionRepository = connectionRepository;
        this.tokenRepository = tokenRepository;
        this.clientRepository = clientRepository;
        this.memberRepository = memberRepository;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 액세스 토큰 → 인증 결과. 토큰 행이 남아 있어도 연결·멤버 상태를 직접 확인한다
     * (동시 리프레시가 폐기된 연결 아래 ACCESS 행을 남길 수 있다).
     */
    @Transactional
    public Optional<McpAuth> authenticate(String accessToken) {
        if (accessToken == null || !accessToken.startsWith(McpTokens.ACCESS_PREFIX)) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        Optional<McpToken> token = tokenRepository.findByTokenHash(McpTokens.sha256Hex(accessToken))
                .filter(t -> t.getType() == McpTokenType.ACCESS)
                .filter(t -> t.getExpiresAt().isAfter(now));
        if (token.isEmpty()) {
            return Optional.empty();
        }
        McpConnection connection = token.get().getConnection();
        if (!connection.isUsable(now, properties.connectionMaxDays())) {
            return Optional.empty();
        }
        Optional<TeamMember> member = memberRepository.findByIdAndDeletedAtIsNull(connection.getMember().getId())
                .filter(m -> !m.isPasswordResetRequired())
                .filter(m -> !passwordChangedAfter(m, connection));
        if (member.isEmpty()) {
            return Optional.empty();
        }
        // 5분에 한 번만 쓴다. @DynamicUpdate 라 last_used_at 컬럼만 갱신된다.
        if (connection.touchIfStale(now)) {
            connectionRepository.save(connection);
        }
        return Optional.of(new McpAuth(AuthPrincipal.from(member.get()), connection.getId(), connection.scopeSet()));
    }

    /** 아직 쓸 수 있는 내 연결(폐기·만료·이후 비밀번호 변경으로 무효가 된 것은 뺀다). 최근 것부터. */
    @Transactional(readOnly = true)
    public List<McpDto.ConnectionResponse> list(Long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        int maxDays = properties.connectionMaxDays();
        Optional<TeamMember> member = memberRepository.findByIdAndDeletedAtIsNull(memberId);
        return connectionRepository.findAllByMemberIdAndRevokedAtIsNullOrderByCreatedAtDesc(memberId).stream()
                .filter(c -> c.isUsable(now, maxDays))
                .filter(c -> member.isPresent() && !passwordChangedAfter(member.get(), c))
                .map(c -> new McpDto.ConnectionResponse(c.getId(), c.getClient().getClientName(),
                        List.copyOf(c.scopeSet()), c.getCreatedAt(), c.getLastUsedAt(),
                        c.getCreatedAt().plusDays(maxDays)))
                .toList();
    }

    /** 설정 페이지의 연결 해제. 없거나 남의 연결이면 notFound(존재 여부를 드러내지 않는다). */
    @Transactional
    public void revoke(Long memberId, Long connectionId) {
        McpConnection connection = connectionRepository.findById(connectionId)
                .filter(c -> c.getMember().getId().equals(memberId))
                .orElseThrow(() -> ApiException.notFound("연결을 찾을 수 없습니다."));
        revokeConnection(connection, LocalDateTime.now(clock));
    }

    /**
     * 연결 폐기의 유일한 경로(설정 페이지 해제, OAuth revoke, 재사용 감지, 재동의 등).
     * 연결의 revoked_at 을 먼저 DB 에 반영(flush)한 뒤 토큰을 한 문장으로 지운다 — 잠금 순서를 리프레시 경로와 같은
     * 연결 행 → 토큰 행으로 맞추고, 동시에 커밋된 리프레시가 만든 토큰까지 함께 지운다.
     */
    @Transactional
    public void revokeConnection(McpConnection connection, LocalDateTime now) {
        if (connection.getRevokedAt() == null) {
            connection.revoke(now);
            connectionRepository.saveAndFlush(connection);
        }
        tokenRepository.deleteByConnectionId(connection.getId());
    }

    /** 만료 토큰과, 30일 넘게 연결이 한 건도 생기지 않은 클라이언트를 지운다. 지운 행 수를 돌려준다. */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    @Transactional
    public int cleanup() {
        LocalDateTime now = LocalDateTime.now(clock);
        int tokens = tokenRepository.deleteExpired(now);
        int clients = clientRepository.deleteUnconnectedCreatedBefore(now.minusDays(UNUSED_CLIENT_DAYS));
        log.info("MCP 정리: 만료 토큰 {}건, 미사용 클라이언트 {}건 삭제", tokens, clients);
        return tokens + clients;
    }

    private static boolean passwordChangedAfter(TeamMember member, McpConnection connection) {
        return member.getPasswordChangedAt() != null
                && connection.getCreatedAt().isBefore(member.getPasswordChangedAt());
    }
}
