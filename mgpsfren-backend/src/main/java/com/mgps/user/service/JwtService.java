package com.mgps.user.service;

import com.mgps.user.entity.AppUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.HashMap;
import java.util.Map;

@Service
public class JwtService {

    private final SecretKey secretKey;
    private final long expirationMs;
    private final long refreshExpirationMs;

    public JwtService(@Value("${app.jwt.secret-key:}") String secretKey,
                      @Value("${app.jwt.expiration}") long expirationMs,
                      @Value("${app.jwt.refresh-expiration}") long refreshExpirationMs) {
        if (secretKey == null || secretKey.isBlank()) {
            throw new IllegalStateException(
                "app.jwt.secret-key is not set. Set the JWT_SECRET environment variable to a long, random value "
                    + "(e.g. `openssl rand -base64 32`) before starting this profile.");
        }
        byte[] keyBytes = secretKey.getBytes(StandardCharsets.UTF_8);
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    public String generateAccessToken(AppUser user) {
        return generateAccessToken(user, null);
    }

    public String generateAccessToken(AppUser user, String tenantId) {
        return generateToken(user, "access", expirationMs, tenantId);
    }

    public String generateRefreshToken(AppUser user) {
        return generateRefreshToken(user, null);
    }

    public String generateRefreshToken(AppUser user, String tenantId) {
        return generateToken(user, "refresh", refreshExpirationMs, tenantId);
    }

    private String generateToken(AppUser user, String tokenType, long expiresInMs, String tenantId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("userId", user.getId().toString());
        claims.put("schoolId", user.getSchoolId() != null ? user.getSchoolId().toString() : null);
        claims.put("tenantId", tenantId);
        claims.put("role", user.getRole() != null ? user.getRole().name() : null);
        claims.put("status", user.getStatus() != null ? user.getStatus().name() : null);
        claims.put("tokenType", tokenType);
        return Jwts.builder()
            .claims(claims)
            .subject(user.getEmail())
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plusMillis(expiresInMs)))
            .signWith(secretKey)
            .compact();
    }

    /**
     * A short-lived, read-only token for head office's support view of a branch (#40). It names the super admin
     * who asked for it and the session that records why; the session is checked on every request.
     */
    public String generateSupportToken(String actorEmail, UUID actorId, UUID schoolId, UUID sessionId, long expiresInMs) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("userId", actorId.toString());
        claims.put("schoolId", schoolId.toString());
        claims.put("tenantId", schoolId.toString());
        claims.put("role", "SCHOOL_ADMIN");
        claims.put("status", "ACTIVE");
        claims.put("tokenType", "access");
        claims.put("support", sessionId.toString());
        return Jwts.builder()
            .claims(claims)
            .subject(actorEmail)
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plusMillis(expiresInMs)))
            .signWith(secretKey)
            .compact();
    }

    /**
     * An access token for an outside AI app (MCP sign-in, step 8). Its type is "mcp", not "access", so it opens
     * nothing but the MCP endpoint named as its audience; it names the connection the person allowed, which is
     * checked on every request so disconnecting the app stops it at once.
     */
    public String generateMcpToken(String email, UUID userId, UUID schoolId, String tenantId, String role,
                                   String audience, String clientId, UUID connectionId, String scope, long expiresInMs) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("jti", UUID.randomUUID().toString());
        claims.put("userId", userId.toString());
        claims.put("schoolId", schoolId != null ? schoolId.toString() : null);
        claims.put("tenantId", tenantId);
        claims.put("role", role);
        claims.put("status", "ACTIVE");
        claims.put("tokenType", "mcp");
        claims.put("client_id", clientId);
        claims.put("conn", connectionId.toString());
        claims.put("scope", scope);
        return Jwts.builder()
            .claims(claims)
            .subject(email)
            .audience().add(audience).and()
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plusMillis(expiresInMs)))
            .signWith(secretKey)
            .compact();
    }

    /** The audiences a token was issued for (empty for the app's own tokens). */
    public java.util.Set<String> extractAudience(String token) {
        java.util.Set<String> aud = parseClaims(token).getAudience();
        return aud != null ? aud : java.util.Set.of();
    }

    /** One claim as text, or null. */
    public String extractClaim(String token, String name) {
        Object v = parseClaims(token).get(name);
        return v != null ? v.toString() : null;
    }

    /** The support session a token belongs to, or null for an ordinary token. */
    public String extractSupportSessionId(String token) {
        Object v = parseClaims(token).get("support");
        return v != null ? v.toString() : null;
    }

    public String extractEmail(String token) {
        return parseClaims(token).getSubject();
    }

    public UUID extractUserId(String token) {
        Object userId = parseClaims(token).get("userId");
        return userId != null ? UUID.fromString(userId.toString()) : null;
    }

    public String extractSchoolIdAsString(String token) {
        Object schoolId = parseClaims(token).get("schoolId");
        return schoolId != null ? schoolId.toString() : null;
    }

    public String extractTenantId(String token) {
        Object tenantId = parseClaims(token).get("tenantId");
        return tenantId != null ? tenantId.toString() : null;
    }

    public String extractRole(String token) {
        Object role = parseClaims(token).get("role");
        return role != null ? role.toString() : null;
    }

    public String extractTokenId(String token) {
        Object jti = parseClaims(token).get("jti");
        return jti != null ? jti.toString() : null;
    }

    public Instant extractExpiration(String token) {
        Date expiration = parseClaims(token).getExpiration();
        return expiration != null ? expiration.toInstant() : null;
    }

    public String extractTokenType(String token) {
        Object tokenType = parseClaims(token).get("tokenType");
        return tokenType != null ? tokenType.toString() : null;
    }

    public boolean isTokenValid(String token) {
        try {
            Claims claims = parseClaims(token);
            return claims.getExpiration() == null || claims.getExpiration().after(new Date());
        } catch (Exception ex) {
            return false;
        }
    }

    public long getExpirationMs() {
        return expirationMs;
    }

    public long getRefreshExpirationMs() {
        return refreshExpirationMs;
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
            .verifyWith(secretKey)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }
}
