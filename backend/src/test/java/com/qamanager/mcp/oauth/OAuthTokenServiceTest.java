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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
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
import static org.mockito.Mockito.when;

class OAuthTokenServiceTest {

    private static final String CLIENT_ID = "client-abc";
    private static final String OTHER_CLIENT_ID = "client-xyz";
    private static final String REDIRECT = "https://claude.ai/api/mcp/auth_callback";
    private static final String VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    private static final String CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
    private static final long MEMBER_ID = 7L;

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
    private final AuthorizationCodeStore codeStore = new AuthorizationCodeStore(new FakeRedis().template);
    private final McpProperties properties = new McpProperties(true, "https://qa.example.com",
            "http://localhost:3000", List.of("claude.ai", "claude.com"), 30, 90);

    // DB 흉내: 리포지토리 mock 이 이 컬렉션을 읽고 쓴다.
    private final Map<String, McpOAuthClient> clients = new HashMap<>();
    private final Map<Long, TeamMember> members = new HashMap<>();
    private final List<McpConnection> connections = new ArrayList<>();
    private final List<McpToken> tokens = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);

    private McpTokenRepository tokenRepository;
    private McpConnectionRepository connectionRepository;
    private OAuthTokenService service;
    private TeamMember member;

    @BeforeEach
    void setUp() {
        addClient(CLIENT_ID, 1L);
        addClient(OTHER_CLIENT_ID, 2L);
        member = new TeamMember("user", "hash", "User", "QA", null);
        ReflectionTestUtils.setField(member, "id", MEMBER_ID);
        members.put(MEMBER_ID, member);

        McpOAuthClientRepository clientRepository = mock(McpOAuthClientRepository.class);
        when(clientRepository.findByClientId(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(clients.get(inv.<String>getArgument(0))));

        TeamMemberRepository memberRepository = mock(TeamMemberRepository.class);
        when(memberRepository.findByIdAndDeletedAtIsNull(anyLong())).thenAnswer(inv -> Optional
                .ofNullable(members.get(inv.<Long>getArgument(0))).filter(m -> m.getDeletedAt() == null));

        McpConnectionRepository connectionRepository = mock(McpConnectionRepository.class);
        when(connectionRepository.save(any(McpConnection.class))).thenAnswer(inv -> {
            McpConnection c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", ids.incrementAndGet());
            connections.add(c);
            return c;
        });
        when(connectionRepository.findAllByMemberIdAndClientIdAndRevokedAtIsNull(anyLong(), anyLong()))
                .thenAnswer(inv -> connections.stream()
                        .filter(c -> c.getMember().getId().equals(inv.getArgument(0))
                                && c.getClient().getId().equals(inv.getArgument(1))
                                && c.getRevokedAt() == null)
                        .toList());
        when(connectionRepository.markUsedIfActive(anyLong(), any(LocalDateTime.class))).thenAnswer(inv -> {
            Optional<McpConnection> c = connections.stream()
                    .filter(x -> x.getId().equals(inv.getArgument(0)) && x.getRevokedAt() == null).findFirst();
            c.ifPresent(x -> ReflectionTestUtils.setField(x, "lastUsedAt", inv.getArgument(1)));
            return c.isPresent() ? 1 : 0;
        });
        this.connectionRepository = connectionRepository;

        tokenRepository = mock(McpTokenRepository.class);
        when(tokenRepository.save(any(McpToken.class))).thenAnswer(inv -> {
            McpToken t = inv.getArgument(0);
            ReflectionTestUtils.setField(t, "id", ids.incrementAndGet());
            tokens.add(t);
            return t;
        });
        when(tokenRepository.findByTokenHash(anyString())).thenAnswer(inv -> tokens.stream()
                .filter(t -> t.getTokenHash().equals(inv.getArgument(0))).findFirst());
        doAnswer(inv -> tokens.removeIf(t -> t.getConnection().getId().equals(inv.getArgument(0))))
                .when(tokenRepository).deleteByConnectionId(anyLong());
        doAnswer(inv -> tokens.removeIf(t -> t.getConnection().getId().equals(inv.getArgument(0))
                && t.getType() == inv.getArgument(1)))
                .when(tokenRepository).deleteByConnectionIdAndType(anyLong(), any(McpTokenType.class));
        when(tokenRepository.markUsedIfUnused(anyLong(), any(LocalDateTime.class))).thenAnswer(inv -> {
            Optional<McpToken> t = tokens.stream()
                    .filter(x -> x.getId().equals(inv.getArgument(0)) && x.getUsedAt() == null).findFirst();
            t.ifPresent(x -> x.markUsed(inv.getArgument(1)));
            return t.isPresent() ? 1 : 0;
        });

        // 연결 폐기는 실제 McpConnectionService 의 공용 경로를 같은 가짜 리포지토리 위에서 돌린다.
        McpConnectionService connectionService = new McpConnectionService(connectionRepository, tokenRepository,
                clientRepository, memberRepository, properties, clock);
        service = new OAuthTokenService(codeStore, clientRepository, connectionRepository, tokenRepository,
                memberRepository, connectionService, properties, clock);
    }

    private void addClient(String clientId, long pk) {
        McpOAuthClient c = new McpOAuthClient(clientId, "Claude", List.of(REDIRECT), LocalDateTime.now());
        ReflectionTestUtils.setField(c, "id", pk);
        clients.put(clientId, c);
    }

    private String code() {
        return codeStore.issue(new AuthorizationGrant(MEMBER_ID, CLIENT_ID, REDIRECT, CHALLENGE, "qa:read qa:write"));
    }

    private OAuthDto.TokenResponse connect() {
        return service.exchangeCode(CLIENT_ID, code(), REDIRECT, VERIFIER);
    }

    private McpToken stored(String rawToken) {
        return tokens.stream().filter(t -> t.getTokenHash().equals(McpTokens.sha256Hex(rawToken))).findFirst()
                .orElse(null);
    }

    private static void assertGrantError(Runnable call, String error) {
        assertThatThrownBy(call::run).isInstanceOf(OAuthException.class).extracting("error").isEqualTo(error);
    }

    @Test
    void 코드를_교환하면_연결_1건과_액세스_리프레시_토큰이_생기고_DB_에는_해시만_남는다() {
        OAuthDto.TokenResponse res = connect();

        assertThat(res.accessToken()).startsWith("qam_at_");
        assertThat(res.refreshToken()).startsWith("qam_rt_");
        assertThat(res.tokenType()).isEqualTo("Bearer");
        assertThat(res.expiresIn()).isEqualTo(3600);
        assertThat(res.scope()).isEqualTo("qa:read qa:write");

        assertThat(connections).hasSize(1);
        McpConnection conn = connections.getFirst();
        assertThat(conn.getMember()).isSameAs(member);
        assertThat(conn.getClient().getClientId()).isEqualTo(CLIENT_ID);
        assertThat(conn.getScopes()).isEqualTo("qa:read qa:write");
        assertThat(conn.getCreatedAt()).isEqualTo(clock.now());

        assertThat(tokens).hasSize(2);
        assertThat(tokens).extracting(McpToken::getTokenHash)
                .doesNotContain(res.accessToken(), res.refreshToken())
                .allMatch(h -> h.matches("[0-9a-f]{64}"));
        McpToken access = stored(res.accessToken());
        McpToken refresh = stored(res.refreshToken());
        assertThat(access.getType()).isEqualTo(McpTokenType.ACCESS);
        assertThat(access.getExpiresAt()).isEqualTo(clock.now().plusHours(1));
        assertThat(refresh.getType()).isEqualTo(McpTokenType.REFRESH);
        assertThat(refresh.getExpiresAt()).isEqualTo(clock.now().plusDays(30));
        assertThat(access.getConnection()).isSameAs(conn);
        assertThat(refresh.getConnection()).isSameAs(conn);
    }

    @Test
    void 같은_client_id_로_다시_동의하면_그_멤버의_이전_연결은_폐기된다() {
        OAuthDto.TokenResponse first = connect();
        McpConnection old = connections.getFirst();

        OAuthDto.TokenResponse second = connect();

        assertThat(connections).hasSize(2);
        assertThat(old.getRevokedAt()).isEqualTo(clock.now());
        assertThat(connections.get(1).getRevokedAt()).isNull();
        assertThat(stored(first.accessToken())).isNull();
        assertThat(stored(first.refreshToken())).isNull();
        assertThat(stored(second.accessToken())).isNotNull();
    }

    @Test
    void code_verifier_가_틀리면_invalid_grant() {
        String code = code();
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code, REDIRECT,
                "wrongwrongwrongwrongwrongwrongwrongwrongwrong"), "invalid_grant");
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code(), REDIRECT, null), "invalid_grant");
        // 실패한 코드도 소비되어 다시 쓸 수 없다
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code, REDIRECT, VERIFIER), "invalid_grant");
        assertThat(connections).isEmpty();
        assertThat(tokens).isEmpty();
    }

    @Test
    void redirect_uri_나_client_id_가_인가_때와_다르면_invalid_grant() {
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code(), REDIRECT + "/", VERIFIER), "invalid_grant");
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code(), null, VERIFIER), "invalid_grant");
        assertGrantError(() -> service.exchangeCode(OTHER_CLIENT_ID, code(), REDIRECT, VERIFIER), "invalid_grant");
        // 등록되지 않은 client_id 는 invalid_client
        assertGrantError(() -> service.exchangeCode("unknown", code(), REDIRECT, VERIFIER), "invalid_client");
        assertGrantError(() -> service.exchangeCode(null, code(), REDIRECT, VERIFIER), "invalid_client");
        assertThat(connections).isEmpty();
        assertThat(tokens).isEmpty();
    }

    @Test
    void 코드를_두_번_쓰면_두_번째는_invalid_grant() {
        String code = code();
        service.exchangeCode(CLIENT_ID, code, REDIRECT, VERIFIER);
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, code, REDIRECT, VERIFIER), "invalid_grant");
        assertGrantError(() -> service.exchangeCode(CLIENT_ID, null, REDIRECT, VERIFIER), "invalid_grant");
        assertThat(connections).hasSize(1);
    }

    @Test
    void 탈퇴했거나_임시_비밀번호_상태인_멤버의_코드는_invalid_grant() {
        member.resetPassword("temp");
        assertGrantError(this::connect, "invalid_grant");

        member.changePassword("new");
        member.softDelete();
        assertGrantError(this::connect, "invalid_grant");
        assertThat(connections).isEmpty();
        assertThat(tokens).isEmpty();
    }

    @Test
    void 리프레시하면_새_토큰_쌍이_나오고_이전_리프레시는_usedAt_이_찍힌다() {
        OAuthDto.TokenResponse first = connect();
        McpToken oldRefresh = stored(first.refreshToken());
        clock.advance(Duration.ofMinutes(30));

        OAuthDto.TokenResponse second = service.refresh(CLIENT_ID, first.refreshToken());

        assertThat(second.accessToken()).startsWith("qam_at_").isNotEqualTo(first.accessToken());
        assertThat(second.refreshToken()).startsWith("qam_rt_").isNotEqualTo(first.refreshToken());
        assertThat(second.scope()).isEqualTo("qa:read qa:write");
        assertThat(second.expiresIn()).isEqualTo(3600);
        assertThat(oldRefresh.getUsedAt()).isEqualTo(clock.now());
        assertThat(stored(first.accessToken())).as("이전 액세스 토큰은 삭제").isNull();
        assertThat(stored(second.accessToken()).getExpiresAt()).isEqualTo(clock.now().plusHours(1));
        assertThat(stored(second.refreshToken()).getExpiresAt()).isEqualTo(clock.now().plusDays(30));
        assertThat(stored(second.refreshToken()).getConnection()).isSameAs(connections.getFirst());
        assertThat(connections.getFirst().getRevokedAt()).isNull();
    }

    @Test
    void 사용된_리프레시_토큰이_10초_지나_다시_오면_연결_전체가_폐기된다() {
        OAuthDto.TokenResponse first = connect();
        OAuthDto.TokenResponse second = service.refresh(CLIENT_ID, first.refreshToken());
        clock.advance(Duration.ofSeconds(11));

        assertGrantError(() -> service.refresh(CLIENT_ID, first.refreshToken()), "invalid_grant");

        assertThat(connections.getFirst().getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).isEmpty();
        assertGrantError(() -> service.refresh(CLIENT_ID, second.refreshToken()), "invalid_grant");
    }

    @Test
    void 사용된_리프레시_토큰이_10초_안에_다시_오면_invalid_grant_지만_연결은_유지된다() {
        OAuthDto.TokenResponse first = connect();
        OAuthDto.TokenResponse second = service.refresh(CLIENT_ID, first.refreshToken());
        clock.advance(Duration.ofSeconds(9));

        assertGrantError(() -> service.refresh(CLIENT_ID, first.refreshToken()), "invalid_grant");

        assertThat(connections.getFirst().getRevokedAt()).isNull();
        assertThat(stored(second.accessToken())).isNotNull();
        OAuthDto.TokenResponse third = service.refresh(CLIENT_ID, second.refreshToken());
        assertThat(third.accessToken()).startsWith("qam_at_");
    }

    @Test
    void 동시에_같은_리프레시_토큰을_쓰면_조건부_갱신에_진_쪽은_invalid_grant() {
        OAuthDto.TokenResponse first = connect();
        // 읽을 때는 usedAt 이 비어 있었지만 다른 요청이 먼저 used_at 을 찍은 상황
        when(tokenRepository.markUsedIfUnused(anyLong(), any(LocalDateTime.class))).thenReturn(0);

        assertGrantError(() -> service.refresh(CLIENT_ID, first.refreshToken()), "invalid_grant");

        assertThat(tokens).hasSize(2);
        assertThat(stored(first.accessToken())).as("진 쪽은 아무것도 바꾸지 않는다").isNotNull();
        assertThat(connections.getFirst().getRevokedAt()).isNull();
    }

    @Test
    void 리프레시_직전에_다른_요청이_연결을_폐기했으면_invalid_grant_이고_새_토큰을_만들지_않는다() {
        OAuthDto.TokenResponse first = connect();
        // 메모리의 연결은 살아 있지만 DB 최신 값으로는 이미 폐기된 상황
        when(connectionRepository.markUsedIfActive(anyLong(), any(LocalDateTime.class))).thenReturn(0);

        assertGrantError(() -> service.refresh(CLIENT_ID, first.refreshToken()), "invalid_grant");

        assertThat(tokens).hasSize(2);
        assertThat(stored(first.refreshToken()).getUsedAt()).isNull();
        assertThat(stored(first.accessToken())).isNotNull();
    }

    @Test
    void 리프레시하면_연결의_마지막_사용_시각이_찍힌다() {
        OAuthDto.TokenResponse first = connect();
        clock.advance(Duration.ofMinutes(1));

        service.refresh(CLIENT_ID, first.refreshToken());

        assertThat(connections.getFirst().getLastUsedAt()).isEqualTo(clock.now());
    }

    @Test
    void 리프레시_토큰이_30일_넘게_쓰이지_않았으면_invalid_grant() {
        OAuthDto.TokenResponse first = connect();
        clock.advance(Duration.ofDays(30).plusSeconds(1));

        assertGrantError(() -> service.refresh(CLIENT_ID, first.refreshToken()), "invalid_grant");
    }

    @Test
    void 연결_후_90일이_지나면_리프레시가_invalid_grant_이고_연결은_폐기된다() {
        OAuthDto.TokenResponse res = connect();
        // 29일마다 회전해 리프레시 토큰은 살아 있지만 연결 절대 수명이 지난다
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofDays(29));
            res = service.refresh(CLIENT_ID, res.refreshToken());
        }
        clock.advance(Duration.ofDays(4));
        String last = res.refreshToken();

        assertGrantError(() -> service.refresh(CLIENT_ID, last), "invalid_grant");

        assertThat(connections.getFirst().getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).isEmpty();
    }

    @Test
    void 비밀번호_변경_이전에_만든_연결은_리프레시할_수_없다() {
        OAuthDto.TokenResponse res = connect();
        ReflectionTestUtils.setField(member, "passwordChangedAt", clock.now().plusMinutes(1));
        clock.advance(Duration.ofMinutes(2));

        assertGrantError(() -> service.refresh(CLIENT_ID, res.refreshToken()), "invalid_grant");

        assertThat(connections.getFirst().getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).isEmpty();
    }

    @Test
    void 탈퇴했거나_임시_비밀번호_상태인_멤버는_리프레시할_수_없다() {
        OAuthDto.TokenResponse res = connect();
        member.softDelete();

        assertGrantError(() -> service.refresh(CLIENT_ID, res.refreshToken()), "invalid_grant");
        assertThat(connections.getFirst().getRevokedAt()).isNotNull();

        ReflectionTestUtils.setField(member, "deletedAt", null);
        OAuthDto.TokenResponse res2 = connect();
        ReflectionTestUtils.setField(member, "passwordResetRequired", true);
        assertGrantError(() -> service.refresh(CLIENT_ID, res2.refreshToken()), "invalid_grant");
    }

    @Test
    void 다른_client_id_로_리프레시하면_invalid_grant() {
        OAuthDto.TokenResponse res = connect();

        assertGrantError(() -> service.refresh(OTHER_CLIENT_ID, res.refreshToken()), "invalid_grant");
        assertGrantError(() -> service.refresh("unknown", res.refreshToken()), "invalid_client");

        assertThat(stored(res.refreshToken()).getUsedAt()).isNull();
        assertThat(service.refresh(CLIENT_ID, res.refreshToken()).accessToken()).startsWith("qam_at_");
    }

    @Test
    void 리프레시_자리에_액세스_토큰이나_모르는_값이_오면_invalid_grant() {
        OAuthDto.TokenResponse res = connect();

        assertGrantError(() -> service.refresh(CLIENT_ID, res.accessToken()), "invalid_grant");
        assertGrantError(() -> service.refresh(CLIENT_ID, "qam_rt_unknown"), "invalid_grant");
        assertGrantError(() -> service.refresh(CLIENT_ID, null), "invalid_grant");
        assertThat(connections.getFirst().getRevokedAt()).isNull();
    }

    @Test
    void 폐기하면_그_연결의_토큰이_모두_무효가_된다() {
        OAuthDto.TokenResponse viaRefresh = connect();
        service.revoke(viaRefresh.refreshToken());
        assertThat(connections.getFirst().getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).isEmpty();
        assertGrantError(() -> service.refresh(CLIENT_ID, viaRefresh.refreshToken()), "invalid_grant");

        OAuthDto.TokenResponse viaAccess = connect();
        service.revoke(viaAccess.accessToken());
        assertThat(connections.get(1).getRevokedAt()).isEqualTo(clock.now());
        assertThat(tokens).isEmpty();

        // 모르는 토큰·빈 값은 조용히 무시
        service.revoke("qam_rt_unknown");
        service.revoke(null);
        service.revoke("");
    }

    @Test
    void 폐기는_연결_폐기를_먼저_반영한_뒤_토큰을_지운다() {
        OAuthDto.TokenResponse res = connect();
        McpConnection conn = connections.getFirst();

        service.revoke(res.accessToken());

        // 잠금 순서: 연결 행 → 토큰 행 (리프레시 경로와 같다)
        InOrder order = inOrder(connectionRepository, tokenRepository);
        order.verify(connectionRepository).saveAndFlush(conn);
        order.verify(tokenRepository).deleteByConnectionId(conn.getId());
    }

    @Test
    void 연결을_폐기한_OAuthException_은_롤백하지_않는다() {
        Transactional tx = OAuthTokenService.class.getAnnotation(Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.noRollbackFor()).contains(OAuthException.class);
    }
}
