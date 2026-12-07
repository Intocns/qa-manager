package com.qamanager.mcp.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.LocalDateTime;

/** 액세스/리프레시 토큰. 원문이 아닌 SHA-256 hex 만 저장한다. */
@Getter
@Entity
@Table(name = "mcp_token")
public class McpToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "connection_id", nullable = false)
    private McpConnection connection;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10)
    private McpTokenType type;

    @Column(name = "token_hash", nullable = false, length = 64, updatable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "used_at")
    private LocalDateTime usedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected McpToken() {}

    public McpToken(McpConnection connection, McpTokenType type, String tokenHash,
                    LocalDateTime expiresAt, LocalDateTime now) {
        this.connection = connection;
        this.type = type;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
        this.createdAt = now;
    }

    public void markUsed(LocalDateTime now) {
        this.usedAt = now;
    }
}
