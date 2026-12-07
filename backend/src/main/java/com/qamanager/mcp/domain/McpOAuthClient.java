package com.qamanager.mcp.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

/** 동적 등록된 OAuth 공개 클라이언트. */
@Getter
@Entity
@Table(name = "mcp_oauth_client")
public class McpOAuthClient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false, length = 64, updatable = false)
    private String clientId;

    @Column(name = "client_name", nullable = false, length = 100)
    private String clientName;

    @Convert(converter = RedirectUrisConverter.class)
    @Column(name = "redirect_uris", nullable = false, columnDefinition = "TEXT")
    private List<String> redirectUris;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    protected McpOAuthClient() {}

    public McpOAuthClient(String clientId, String clientName, List<String> redirectUris, LocalDateTime now) {
        this.clientId = clientId;
        this.clientName = clientName;
        this.redirectUris = List.copyOf(redirectUris);
        this.createdAt = now;
    }

    public void markUsed(LocalDateTime now) {
        this.lastUsedAt = now;
    }
}
