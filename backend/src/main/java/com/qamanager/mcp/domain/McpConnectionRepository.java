package com.qamanager.mcp.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface McpConnectionRepository extends JpaRepository<McpConnection, Long> {

    List<McpConnection> findAllByMemberIdAndRevokedAtIsNullOrderByCreatedAtDesc(Long memberId);

    /** clientPk 는 mcp_oauth_client.id (client_id 문자열이 아님). */
    List<McpConnection> findAllByMemberIdAndClientIdAndRevokedAtIsNull(Long memberId, Long clientPk);
}
