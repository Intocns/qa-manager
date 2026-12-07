package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface McpOAuthClientRepository extends JpaRepository<McpOAuthClient, Long> {

    Optional<McpOAuthClient> findByClientId(String clientId);
}
