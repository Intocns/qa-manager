-- ============================================================
-- MCP OAuth
--  - mcp_oauth_client : 동적 등록(RFC 7591)된 공개 클라이언트
--  - mcp_connection   : 멤버 × 클라이언트의 승인 1건 (설정 페이지의 한 줄)
--  - mcp_token        : 액세스/리프레시 토큰 (SHA-256 hex 만 저장)
-- ============================================================

CREATE TABLE mcp_oauth_client (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    client_id      VARCHAR(64)  NOT NULL,
    client_name    VARCHAR(100) NOT NULL,
    redirect_uris  TEXT         NOT NULL,          -- JSON 배열
    created_at     DATETIME(6)  NOT NULL,
    last_used_at   DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mcp_oauth_client_client_id (client_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE mcp_connection (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    member_id     BIGINT       NOT NULL,
    client_id     BIGINT       NOT NULL,
    scopes        VARCHAR(100) NOT NULL,           -- 공백 구분
    created_at    DATETIME(6)  NOT NULL,
    last_used_at  DATETIME(6)  NULL,
    revoked_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    KEY idx_mcp_connection_member (member_id, revoked_at),
    KEY idx_mcp_connection_client (client_id),
    CONSTRAINT fk_mcp_connection_member FOREIGN KEY (member_id) REFERENCES team_member(id) ON DELETE CASCADE,
    CONSTRAINT fk_mcp_connection_client FOREIGN KEY (client_id) REFERENCES mcp_oauth_client(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE mcp_token (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    connection_id  BIGINT       NOT NULL,
    type           VARCHAR(10)  NOT NULL,          -- ACCESS / REFRESH
    token_hash     VARCHAR(64)  NOT NULL,          -- SHA-256 hex
    expires_at     DATETIME(6)  NOT NULL,
    used_at        DATETIME(6)  NULL,
    created_at     DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_mcp_token_hash (token_hash),
    KEY idx_mcp_token_connection (connection_id),
    KEY idx_mcp_token_expires (expires_at),
    CONSTRAINT fk_mcp_token_connection FOREIGN KEY (connection_id) REFERENCES mcp_connection(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
