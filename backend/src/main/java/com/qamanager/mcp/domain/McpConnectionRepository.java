package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

import java.util.List;

public interface McpConnectionRepository extends JpaRepository<McpConnection, Long> {

    List<McpConnection> findAllByMemberIdAndRevokedAtIsNullOrderByCreatedAtDesc(Long memberId);

    /** clientPk 는 mcp_oauth_client.id (client_id 문자열이 아님). */
    List<McpConnection> findAllByMemberIdAndClientIdAndRevokedAtIsNull(Long memberId, Long clientPk);

    /**
     * 폐기되지 않은 연결이면 last_used_at 을 찍고 1, 폐기됐으면 0. 스냅샷이 아닌 최신 행으로 판정하고(조건부 UPDATE)
     * 커밋까지 그 행을 잡고 있어, 같은 트랜잭션에서 새 토큰을 내는 동안 다른 요청의 폐기와 겹치지 않는다.
     */
    @Modifying
    @Query("update McpConnection c set c.lastUsedAt = :now where c.id = :id and c.revokedAt is null")
    int markUsedIfActive(@Param("id") Long id, @Param("now") LocalDateTime now);
}
