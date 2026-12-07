package com.qamanager.mcp;

import com.qamanager.common.ApiException;
import com.qamanager.mcp.domain.McpConnection;
import com.qamanager.mcp.domain.McpConnectionRepository;
import com.qamanager.mcp.domain.McpOAuthClient;
import com.qamanager.mcp.domain.McpOAuthClientRepository;
import com.qamanager.mcp.domain.McpToken;
import com.qamanager.mcp.domain.McpTokenRepository;
import com.qamanager.mcp.domain.McpTokenType;
import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class McpConnectionServiceTest {

    private static final long MEMBER_ID = 7L;
    private static final long OTHER_MEMBER_ID = 8L;

    /** 테스트가 시간을 움직일 수 있는 시계. */
    private static final class MutableClock extends Clock {
        private Instant instant = LocalDateTime.of(2026, 12, 7, 10, 0).atZone(ZoneId.systemDefault()).toInstant();

        void advance(Duration d) {
            instant = instant.plus(d);
        }

        LocalDateTime now() {
            return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
        }

        @Override public ZoneId getZone() { return ZoneId.systemDefault(); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }

    private final MutableClock clock = new MutableClock();
    private final McpProperties properties = new McpProperties(true, "http://localhost:8080",
            "http://localhost:3000", List.of("claude.ai"), 30, 90);

    private final Map<Long, TeamMember> members = new HashMap<>();
    private final List<McpConnection> connections = new ArrayList<>();
    private final List<McpToken> tokens = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);

    private McpConnectionRepository connectionRepository;
    private McpTokenRepository tokenRepository;
    private McpOAuthClientRepository clientRepository;
    private McpConnectionService service;
    private TeamMember member;
    private TeamMember other;
    private McpOAuthClient client;

    @BeforeEach
    void setUp() {
        member = member(MEMBER_ID, "user");
        other = member(OTHER_MEMBER_ID, "other");
        client = new McpOAuthClient("client-abc", "Claude", List.of("https://claude.ai/cb"), clock.now());
        ReflectionTestUtils.setField(client, "id", 1L);

        TeamMemberRepository memberRepository = mock(TeamMemberRepository.class);
        when(memberRepository.findByIdAndDeletedAtIsNull(anyLong())).thenAnswer(inv -> Optional
                .ofNullable(members.get(inv.<Long>getArgument(0))).filter(m -> m.getDeletedAt() == null));

        connectionRepository = mock(McpConnectionRepository.class);
        when(connectionRepository.findById(anyLong())).thenAnswer(inv -> connections.stream()
                .filter(c -> c.getId().equals(inv.getArgument(0))).findFirst());
        when(connectionRepository.findAllByMemberIdAndRevokedAtIsNullOrderByCreatedAtDesc(anyLong()))
                .thenAnswer(inv -> connections.stream()
                        .filter(c -> c.getMember().getId().equals(inv.getArgument(0)) && c.getRevokedAt() == null)
                        .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                        .toList());

        tokenRepository = mock(McpTokenRepository.class);
        when(tokenRepository.findByTokenHash(anyString())).thenAnswer(inv -> tokens.stream()
                .filter(t -> t.getTokenHash().equals(inv.getArgument(0))).findFirst());
        doAnswer(inv -> tokens.removeIf(t -> t.getConnection().getId().equals(inv.getArgument(0))))
                .when(tokenRepository).deleteByConnectionId(anyLong());

        clientRepository = mock(McpOAuthClientRepository.class);

        service = new McpConnectionService(connectionRepository, tokenRepository, clientRepository,
                memberRepository, properties, clock);
    }

    private TeamMember member(long id, String username) {
        TeamMember m = new TeamMember(username, "hash", username, "QA", null);
        ReflectionTestUtils.setField(m, "id", id);
        members.put(id, m);
        return m;
    }

    private McpConnection connection(TeamMember owner, String scopes) {
        McpConnection c = new McpConnection(owner, client, scopes, clock.now());
        ReflectionTestUtils.setField(c, "id", ids.incrementAndGet());
        connections.add(c);
        return c;
    }

    /** 원문 토큰을 만들어 해시만 저장하고 원문을 돌려준다. */
    private String token(McpConnection c, McpTokenType type, Duration ttl) {
        String raw = McpTokens.generate(type == McpTokenType.ACCESS ? McpTokens.ACCESS_PREFIX : McpTokens.REFRESH_PREFIX);
        McpToken t = new McpToken(c, type, McpTokens.sha256Hex(raw), clock.now().plus(ttl), clock.now());
        ReflectionTestUtils.setField(t, "id", ids.incrementAndGet());
        tokens.add(t);
        return raw;
    }

    private String accessToken(McpConnection c) {
        return token(c, McpTokenType.ACCESS, Duration.ofHours(1));
    }

    // ── authenticate ──

    @Test
    void 유효한_액세스_토큰이면_멤버와_범위를_돌려준다() {
        McpConnection c = connection(member, "qa:read qa:write");
        String access = accessToken(c);

        Optional<McpAuth> auth = service.authenticate(access);

        assertThat(auth).isPresent();
        assertThat(auth.get().principal().id()).isEqualTo(MEMBER_ID);
        assertThat(auth.get().principal().username()).isEqualTo("user");
        assertThat(auth.get().connectionId()).isEqualTo(c.getId());
        assertThat(auth.get().scopes()).containsExactly("qa:read", "qa:write");
    }

    @Test
    void 리프레시_토큰이나_모르는_토큰이나_qam_at_접두사가_없는_값은_거부() {
        McpConnection c = connection(member, "qa:read");
        String refresh = token(c, McpTokenType.REFRESH, Duration.ofDays(30));
        String access = accessToken(c);

        assertThat(service.authenticate(refresh)).isEmpty();
        assertThat(service.authenticate("qam_at_unknown")).isEmpty();
        // 접두사가 없으면 해시가 맞더라도 조회하지 않는다
        assertThat(service.authenticate(access.substring(McpTokens.ACCESS_PREFIX.length()))).isEmpty();
        assertThat(service.authenticate("eyJhbGciOiJIUzI1NiJ9.e30.sig")).isEmpty();
        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate("")).isEmpty();
    }

    @Test
    void 만료된_액세스_토큰은_거부() {
        McpConnection c = connection(member, "qa:read");
        String access = accessToken(c);
        clock.advance(Duration.ofHours(1));

        assertThat(service.authenticate(access)).isEmpty();
    }

    @Test
    void 폐기된_연결은_거부() {
        McpConnection c = connection(member, "qa:read");
        String access = accessToken(c);
        // 동시 리프레시 때문에 폐기된 연결 아래 ACCESS 행이 남아 있을 수 있다 — 행이 있어도 거부해야 한다
        c.revoke(clock.now());

        assertThat(service.authenticate(access)).isEmpty();
    }

    @Test
    void 연결_후_90일이_지났으면_거부() {
        McpConnection c = connection(member, "qa:read");
        clock.advance(Duration.ofDays(90));
        String access = accessToken(c); // 토큰 자체는 방금 발급돼 유효

        assertThat(service.authenticate(access)).isEmpty();
    }

    @Test
    void 탈퇴한_멤버는_거부() {
        String access = accessToken(connection(member, "qa:read"));
        member.softDelete();

        assertThat(service.authenticate(access)).isEmpty();
    }

    @Test
    void 임시_비밀번호_상태_멤버는_거부() {
        String access = accessToken(connection(member, "qa:read"));
        member.resetPassword("temp");

        assertThat(service.authenticate(access)).isEmpty();
    }

    @Test
    void 비밀번호_변경_이전에_만든_연결은_거부() {
        McpConnection c = connection(member, "qa:read");
        clock.advance(Duration.ofMinutes(1));
        ReflectionTestUtils.setField(member, "passwordChangedAt", clock.now());
        String access = accessToken(c);

        assertThat(service.authenticate(access)).isEmpty();

        // 비밀번호 변경 이후에 만든 연결은 통과
        clock.advance(Duration.ofMinutes(1));
        McpConnection fresh = connection(member, "qa:read");
        assertThat(service.authenticate(accessToken(fresh))).isPresent();
    }

    @Test
    void 인증에_성공하면_마지막_사용_시각이_5분에_한_번_갱신된다() {
        McpConnection c = connection(member, "qa:read");
        String access = accessToken(c);

        service.authenticate(access);
        assertThat(c.getLastUsedAt()).isEqualTo(clock.now());
        LocalDateTime first = clock.now();

        clock.advance(Duration.ofMinutes(4));
        service.authenticate(access);
        assertThat(c.getLastUsedAt()).isEqualTo(first);
        verify(connectionRepository, times(1)).save(c);

        clock.advance(Duration.ofMinutes(1));
        service.authenticate(access);
        assertThat(c.getLastUsedAt()).isEqualTo(clock.now());
        verify(connectionRepository, times(2)).save(c);
    }

    @Test
    void 거부되면_마지막_사용_시각을_건드리지_않는다() {
        McpConnection c = connection(member, "qa:read");
        String access = accessToken(c);
        member.softDelete();

        service.authenticate(access);

        assertThat(c.getLastUsedAt()).isNull();
        verify(connectionRepository, never()).save(any());
    }

    // ── list ──

    @Test
    void 목록은_폐기되지_않고_수명이_남은_내_연결만_나온다() {
        McpConnection expired = connection(member, "qa:read");
        clock.advance(Duration.ofDays(60));
        McpConnection revoked = connection(member, "qa:read");
        revoked.revoke(clock.now());
        connection(other, "qa:read");
        clock.advance(Duration.ofDays(1));
        McpConnection mine = connection(member, "qa:read qa:write");
        clock.advance(Duration.ofDays(30)); // expired 는 91일째
        mine.touchIfStale(clock.now());

        List<McpDto.ConnectionResponse> list = service.list(MEMBER_ID);

        assertThat(list).extracting(McpDto.ConnectionResponse::id).containsExactly(mine.getId());
        assertThat(expired.getRevokedAt()).as("목록 조회는 상태를 바꾸지 않는다").isNull();
        McpDto.ConnectionResponse row = list.getFirst();
        assertThat(row.clientName()).isEqualTo("Claude");
        assertThat(row.scopes()).containsExactly("qa:read", "qa:write");
        assertThat(row.createdAt()).isEqualTo(mine.getCreatedAt());
        assertThat(row.lastUsedAt()).isEqualTo(clock.now());
        assertThat(row.expiresAt()).isEqualTo(mine.getCreatedAt().plusDays(90));
    }

    @Test
    void 비밀번호_변경으로_더는_쓸_수_없는_연결은_목록에서_뺀다() {
        McpConnection before = connection(member, "qa:read");
        clock.advance(Duration.ofMinutes(1));
        ReflectionTestUtils.setField(member, "passwordChangedAt", clock.now());
        clock.advance(Duration.ofMinutes(1));
        McpConnection after = connection(member, "qa:read");

        assertThat(service.list(MEMBER_ID)).extracting(McpDto.ConnectionResponse::id)
                .containsExactly(after.getId())
                .doesNotContain(before.getId());
    }

    // ── revoke ──

    @Test
    void 내_연결을_해제하면_폐기를_먼저_반영한_뒤_토큰을_지운다() {
        McpConnection c = connection(member, "qa:read");
        String access = accessToken(c);
        token(c, McpTokenType.REFRESH, Duration.ofDays(30));
        McpConnection keep = connection(member, "qa:read");
        accessToken(keep);

        service.revoke(MEMBER_ID, c.getId());

        assertThat(c.getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).allMatch(t -> t.getConnection() == keep);
        assertThat(service.authenticate(access)).isEmpty();
        // 잠금 순서: 연결 행 → 토큰 행 (리프레시 경로와 같다)
        InOrder order = inOrder(connectionRepository, tokenRepository);
        order.verify(connectionRepository).saveAndFlush(c);
        order.verify(tokenRepository).deleteByConnectionId(c.getId());
    }

    @Test
    void 이미_폐기된_내_연결을_다시_해제하면_남은_토큰만_지운다() {
        McpConnection c = connection(member, "qa:read");
        LocalDateTime revokedAt = clock.now();
        c.revoke(revokedAt);
        accessToken(c);
        clock.advance(Duration.ofMinutes(1));

        service.revoke(MEMBER_ID, c.getId());

        assertThat(c.getRevokedAt()).isEqualTo(revokedAt);
        assertThat(tokens).isEmpty();
        verify(connectionRepository, never()).saveAndFlush(any());
    }

    @Test
    void 남의_연결을_해제하려_하면_notFound() {
        McpConnection theirs = connection(other, "qa:read");
        accessToken(theirs);

        assertThatThrownBy(() -> service.revoke(MEMBER_ID, theirs.getId()))
                .isInstanceOf(ApiException.class).extracting("status").hasToString("404 NOT_FOUND");
        assertThatThrownBy(() -> service.revoke(MEMBER_ID, 9999L))
                .isInstanceOf(ApiException.class).extracting("status").hasToString("404 NOT_FOUND");

        assertThat(theirs.getRevokedAt()).isNull();
        assertThat(tokens).hasSize(1);
        verify(tokenRepository, never()).deleteByConnectionId(anyLong());
    }

    // ── cleanup ──

    @Test
    void 정리_작업은_만료_토큰과_30일간_연결에_쓰이지_않은_클라이언트를_지운다() throws Exception {
        when(tokenRepository.deleteExpired(any(LocalDateTime.class))).thenReturn(3);
        when(clientRepository.deleteUnconnectedCreatedBefore(any(LocalDateTime.class))).thenReturn(2);

        int deleted = service.cleanup();

        assertThat(deleted).isEqualTo(5);
        verify(tokenRepository).deleteExpired(clock.now());
        verify(clientRepository).deleteUnconnectedCreatedBefore(clock.now().minusDays(30));

        var method = McpConnectionService.class.getMethod("cleanup");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled.cron()).isEqualTo("0 30 4 * * *");
        assertThat(scheduled.zone()).isEqualTo("Asia/Seoul");
        assertThat(method.getAnnotation(Transactional.class)).as("벌크 삭제는 트랜잭션 안에서").isNotNull();
    }
}
