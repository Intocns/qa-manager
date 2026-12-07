package com.qamanager.mcp.domain;

import com.qamanager.member.TeamMember;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 멤버가 클라이언트를 승인한 1건. 설정 페이지의 한 줄.
 *
 * {@code @DynamicUpdate}: 바뀐 컬럼만 UPDATE 한다. last_used_at 갱신이 읽어 둔 옛 revoked_at(null)을 다시 써서
 * 그 사이 커밋된 폐기를 되돌리거나, 폐기가 옛 last_used_at 을 덮어쓰지 않게 한다.
 */
@Getter
@DynamicUpdate
@Entity
@Table(name = "mcp_connection")
public class McpConnection {

    /** last_used_at 갱신 최소 간격. */
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(5);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private TeamMember member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "client_id", nullable = false)
    private McpOAuthClient client;

    /** 공백 구분. */
    @Column(name = "scopes", nullable = false, length = 100)
    private String scopes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    protected McpConnection() {}

    public McpConnection(TeamMember member, McpOAuthClient client, String scopes, LocalDateTime now) {
        this.member = member;
        this.client = client;
        this.scopes = scopes;
        this.createdAt = now;
    }

    /** 폐기되지 않았고 생성 후 maxDays 가 지나지 않았으면 사용 가능. */
    public boolean isUsable(LocalDateTime now, int maxDays) {
        return revokedAt == null && createdAt.plusDays(maxDays).isAfter(now);
    }

    public Set<String> scopeSet() {
        Set<String> set = new LinkedHashSet<>();
        Arrays.stream(scopes.split("\\s+")).filter(s -> !s.isEmpty()).forEach(set::add);
        return set;
    }

    public void revoke(LocalDateTime now) {
        this.revokedAt = now;
    }

    /** lastUsedAt 이 null 이거나 5분 이상 지났으면 갱신하고 true. */
    public boolean touchIfStale(LocalDateTime now) {
        if (lastUsedAt != null && lastUsedAt.plus(TOUCH_INTERVAL).isAfter(now)) {
            return false;
        }
        this.lastUsedAt = now;
        return true;
    }
}
