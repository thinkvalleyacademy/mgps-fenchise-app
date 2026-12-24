package com.mgps.mcp.oauth;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A one-time secret in the sign-in flow (master database). Only its SHA-256 is kept.
 * <ul>
 *   <li>REQUEST: an app asked to connect; waits for the person on the consent page (10 minutes).</li>
 *   <li>CODE: the person allowed it; the app swaps the code for tokens once, with its PKCE verifier (5 minutes).</li>
 *   <li>REFRESH: gets a new access token once, then is replaced (rotation); 30 days.</li>
 * </ul>
 */
@Entity
@Table(name = "mcp_oauth_grants", indexes = {
    @Index(name = "ux_mcp_oauth_grant_hash", columnList = "token_hash", unique = true),
    @Index(name = "ix_mcp_oauth_grant_conn", columnList = "connection_id"),
    @Index(name = "ix_mcp_oauth_grant_expires", columnList = "expires_at")
})
public class OAuthGrant {

    public enum Kind { REQUEST, CODE, REFRESH }

    @Id
    public UUID id = UUID.randomUUID();

    @Enumerated(EnumType.STRING)
    @Column(length = 10, nullable = false)
    public Kind kind;

    @Column(name = "token_hash", length = 64, nullable = false)
    public String tokenHash;

    @Column(name = "client_id", length = 40, nullable = false)
    public String clientId;

    /** Set for CODE and REFRESH. */
    @Column(name = "connection_id")
    public UUID connectionId;

    @Column(name = "redirect_uri", length = 500)
    public String redirectUri;

    /** The app's own state value, handed back with the code. */
    @Column(length = 500)
    public String state;

    @Column(name = "code_challenge", length = 128)
    public String codeChallenge;

    @Column(length = 200)
    public String resource;

    @Column(length = 100)
    public String scope;

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "expires_at", nullable = false)
    public LocalDateTime expiresAt;

    @Column(name = "used_at")
    public LocalDateTime usedAt;
}
