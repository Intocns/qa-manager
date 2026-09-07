package com.qamanager.member;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

class TeamMemberPasswordTokenTest {

    @Test
    void 비밀번호를_바꾼_적이_없으면_어떤_토큰도_무효화하지_않는다() {
        TeamMember m = new TeamMember("u", "h", "n", null, null);
        assertThat(m.isTokenIssuedBeforePasswordChange(Instant.now().minusSeconds(3600))).isFalse();
        assertThat(m.isTokenIssuedBeforePasswordChange(null)).isFalse();
    }

    @Test
    void 변경_이전에_발급된_토큰만_무효화하고_같은_초와_이후_발급분은_유효하다() {
        TeamMember m = new TeamMember("u", "h", "n", null, null);
        Instant before = Instant.now().minusSeconds(5);
        m.changePassword("new-hash");
        Instant sameSecond = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant after = Instant.now().plusSeconds(5);

        assertThat(m.isTokenIssuedBeforePasswordChange(before)).isTrue();
        assertThat(m.isTokenIssuedBeforePasswordChange(sameSecond)).isFalse();
        assertThat(m.isTokenIssuedBeforePasswordChange(after)).isFalse();
        assertThat(m.isPasswordResetRequired()).isFalse();
    }

    @Test
    void 초기화는_임시_비밀번호_상태를_걸고_변경은_해제한다() {
        TeamMember m = new TeamMember("u", "h", "n", null, null);
        m.resetPassword("temp-hash");
        assertThat(m.isPasswordResetRequired()).isTrue();
        assertThat(m.getPasswordHash()).isEqualTo("temp-hash");
        m.changePassword("final-hash");
        assertThat(m.isPasswordResetRequired()).isFalse();
        assertThat(m.getPasswordHash()).isEqualTo("final-hash");
    }
}
