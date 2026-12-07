package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface McpTokenRepository extends JpaRepository<McpToken, Long> {

    Optional<McpToken> findByTokenHash(String hash);

    /**
     * 연결의 토큰을 한 문장으로 지운다(벌크 DELETE). 엔티티를 하나씩 읽어 지우는 파생 삭제는 그 사이 다른 트랜잭션이
     * 바꾼 행에 걸려 실패할 수 있다. 직접 부르지 말고 {@code McpConnectionService.revokeConnection} 을 쓴다
     * — 연결 폐기를 먼저 반영해 잠금 순서(연결 → 토큰)를 리프레시 경로와 맞춘다.
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from McpToken t where t.connection.id = :connectionId")
    void deleteByConnectionId(@Param("connectionId") Long connectionId);

    /** 연결의 한 종류 토큰을 한 문장으로 지운다(리프레시 때 이전 ACCESS 정리). 파생 삭제와 달리 행을 하나씩 읽지 않는다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from McpToken t where t.connection.id = :connectionId and t.type = :type")
    void deleteByConnectionIdAndType(@Param("connectionId") Long connectionId, @Param("type") McpTokenType type);

    /**
     * used_at 이 비어 있을 때만 찍는 조건부 UPDATE. 바뀐 행 수(0 또는 1)를 돌려준다.
     * 같은 리프레시 토큰으로 동시에 온 요청 중 하나만 1 을 받는다(행 잠금 후 최신 값으로 WHERE 재평가).
     */
    @Modifying
    @Query("update McpToken t set t.usedAt = :now where t.id = :id and t.usedAt is null")
    int markUsedIfUnused(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** 만료 시각이 t 이전인 토큰을 벌크 삭제(정리 작업). */
    @Modifying
    @Query("delete from McpToken t where t.expiresAt < :t")
    int deleteExpired(@Param("t") LocalDateTime t);
}
