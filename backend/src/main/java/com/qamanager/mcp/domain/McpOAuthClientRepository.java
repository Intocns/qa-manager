package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface McpOAuthClientRepository extends JpaRepository<McpOAuthClient, Long> {

    Optional<McpOAuthClient> findByClientId(String clientId);

    /** t 이전에 등록됐고 연결(폐기된 것 포함)이 한 건도 없는 클라이언트를 벌크 삭제(정리 작업). */
    @Modifying
    @Query("delete from McpOAuthClient c where c.createdAt < :t "
            + "and not exists (select 1 from McpConnection x where x.client = c)")
    int deleteUnconnectedCreatedBefore(@Param("t") LocalDateTime t);
}
