package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface McpTokenRepository extends JpaRepository<McpToken, Long> {

    Optional<McpToken> findByTokenHash(String hash);

    @Modifying
    void deleteByConnectionId(Long connectionId);

    @Modifying
    void deleteByConnectionIdAndType(Long connectionId, McpTokenType type);

    /**
     * used_at 이 비어 있을 때만 찍는 조건부 UPDATE. 바뀐 행 수(0 또는 1)를 돌려준다.
     * 같은 리프레시 토큰으로 동시에 온 요청 중 하나만 1 을 받는다(행 잠금 후 최신 값으로 WHERE 재평가).
     */
    @Modifying
    @Query("update McpToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")
    int markUsedIfUnused(@Param("id") Long id, @Param("now") LocalDateTime now);

    @Modifying
    long deleteByExpiresAtBefore(LocalDateTime t);
}
