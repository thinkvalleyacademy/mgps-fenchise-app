package com.mgps.mcp.oauth;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * An outside AI app (Claude Desktop, Gemini CLI, ...) that registered itself to sign people in (master database).
 * Public clients only: there is no client secret, PKCE protects the code instead.
 */
@Entity
@Table(name = "mcp_oauth_clients")
public class OAuthClient {

    @Id
    @Column(length = 40)
    public String id;

    @Column(length = 80, nullable = false)
    public String name;

    /** One per line, matched exactly. */
    @Column(name = "redirect_uris", length = 2600, nullable = false)
    public String redirectUris;

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    public List<String> redirects() {
        return Arrays.stream(redirectUris.split("\n")).filter(s -> !s.isBlank()).toList();
    }
}
