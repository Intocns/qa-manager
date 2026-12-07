package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;

import java.time.LocalDateTime;
import java.util.Optional;

public interface McpTokenRepository extends JpaRepository<McpToken, Long> {

    Optional<McpToken> findByTokenHash(String hash);

    @Modifying
    void deleteByConnectionId(Long connectionId);

    @Modifying
    long deleteByExpiresAtBefore(LocalDateTime t);
}
