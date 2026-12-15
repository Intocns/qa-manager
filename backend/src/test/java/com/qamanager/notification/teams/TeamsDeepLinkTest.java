package com.qamanager.notification.teams;

import com.qamanager.notification.teams.TeamsNotifier.NotificationPayload;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Teams 카드 버튼이 실제 화면 주소로 연결되는지 */
class TeamsDeepLinkTest {

    private final TeamsNotifier notifier =
        new TeamsNotifier(null, null, null, null, null, "https://qa.example.com,http://localhost:3000");

    @Test
    void 알림_대상에_맞는_화면으로_연결한다() {
        assertThat(link(2L, 3L, null)).isEqualTo("https://qa.example.com/qa/3");
        assertThat(link(2L, null, 4L)).isEqualTo("https://qa.example.com/run/4?scope=mine");
        assertThat(link(2L, null, null)).isEqualTo("https://qa.example.com/project/2");
        assertThat(link(null, null, null)).isNull();
    }

    private String link(Long projectId, Long qaItemId, Long testRunId) {
        return notifier.buildDeepLink(new NotificationPayload("t", "제목", "본문", projectId, "쇼핑몰", qaItemId, testRunId, null));
    }
}
