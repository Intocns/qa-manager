package com.qamanager.integration.github;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

/**
 * GitHub App Manifest flow 의 anti-forgery {@code state}.
 *
 * manifest 를 시작한 관리자와 요청한 조직을 state 에 묶어 Redis 에 보관하고(GitHub code 유효기간과 같은 1시간),
 * conversion 때 같은 관리자가 같은 state 를 들고 왔을 때만 1회 소비한다.
 * 이것이 없으면 공격자가 자기 GitHub App 으로 만든 code 를 `/settings/github?code=...` 링크로 관리자에게 보내
 * 이 인스턴스의 연동을 공격자 소유 앱으로 바꿔치기할 수 있다 (OAuth login-CSRF 와 같은 유형).
 */
@Component
public class GithubManifestStateStore {

    private static final String PREFIX = "github:manifest-state:";
    private static final Duration TTL = Duration.ofHours(1);
    private static final int MAX_STATE_LENGTH = 128;

    private final StringRedisTemplate redis;
    private final SecureRandom random = new SecureRandom();

    public GithubManifestStateStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** state 에 묶인 정보. organization 은 개인 계정 흐름이면 null. */
    public record Issued(Long adminId, String organization) {}

    public String issue(Long adminId, String organization) {
        byte[] buf = new byte[32];
        random.nextBytes(buf);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
        String org = organization == null ? "" : organization.trim();
        redis.opsForValue().set(PREFIX + state, adminId + "|" + org, TTL);
        return state;
    }

    /** 1회용 소비. 없거나(만료 포함) 다른 관리자가 시작한 흐름이면 empty. */
    public Optional<Issued> consume(String state, Long adminId) {
        if (state == null || state.isBlank() || state.length() > MAX_STATE_LENGTH || adminId == null) {
            return Optional.empty();
        }
        String value = redis.opsForValue().getAndDelete(PREFIX + state);
        if (value == null) return Optional.empty();
        int sep = value.indexOf('|');
        if (sep < 0) return Optional.empty();
        long boundAdmin;
        try {
            boundAdmin = Long.parseLong(value.substring(0, sep));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (boundAdmin != adminId) return Optional.empty();
        String org = value.substring(sep + 1);
        return Optional.of(new Issued(boundAdmin, org.isEmpty() ? null : org));
    }
}
