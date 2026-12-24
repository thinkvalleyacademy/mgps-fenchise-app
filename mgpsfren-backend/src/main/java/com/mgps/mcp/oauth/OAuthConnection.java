package com.mgps.mcp.oauth;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One person's "Allow" for one outside app (master database). Every token the app gets names this row, so
 * revoking it (by the person, or by reuse of an old token) stops the app at once.
 */
@Entity
@Table(name = "mcp_oauth_connections", indexes = @Index(name = "ix_mcp_oauth_conn_user", columnList = "user_id"))
public class OAuthConnection {

    @Id
    public UUID id = UUID.randomUUID();

    @Column(name = "client_id", length = 40, nullable = false)
    public String clientId;

    @Column(name = "user_id", nullable = false)
    public UUID userId;

    /** The branch the person was signed in to when they allowed it; null for head office. */
    @Column(name = "school_id")
    public UUID schoolId;

    @Column(length = 255, nullable = false)
    public String email;

    @Column(length = 30, nullable = false)
    public String role;

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "last_used_at")
    public LocalDateTime lastUsedAt;

    @Column(name = "revoked_at")
    public LocalDateTime revokedAt;

    /** Why it ended: PERSON (they disconnected it), REUSE (an old token came back), HEAD_OFFICE. */
    @Column(name = "revoked_reason", length = 20)
    public String revokedReason;
}
