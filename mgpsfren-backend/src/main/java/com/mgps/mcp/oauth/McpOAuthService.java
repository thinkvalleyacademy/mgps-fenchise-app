package com.mgps.mcp.oauth;

import com.mgps.ai.AiAssistantService;
import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.headoffice.settings.HoSettingsService;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.UserRole;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.service.JwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * MCP sign-in for outside AI apps (step 8): the backend is both the OAuth 2.1 authorization server and the
 * protected resource ({@code /api/mcp}), as the MCP authorization spec describes.
 *
 * <p>An app registers itself (dynamic client registration, public clients only), sends the person here
 * to sign in and press Allow, and swaps the one-time code for tokens with its PKCE verifier. The access
 * token works on {@code /api/mcp} only, for one hour; the refresh token works once and is replaced each
 * time. If an old code or refresh token ever comes back, someone copied it: the whole connection ends.
 *
 * <p>Head office decides whether outside apps may connect at all ({@code aiExternalClients}), and the
 * same branch list as the Ask box applies. Children's names are never sent to an outside app.
 */
@Service
public class McpOAuthService {

    private static final Logger log = LoggerFactory.getLogger(McpOAuthService.class);

    public static final String SCOPE = "mcp:read";
    static final Duration REQUEST_TTL = Duration.ofMinutes(10);
    static final Duration CODE_TTL = Duration.ofMinutes(5);
    static final Duration ACCESS_TTL = Duration.ofHours(1);
    static final Duration REFRESH_TTL = Duration.ofDays(30);
    static final int MAX_CLIENTS = 500;
    static final int MAX_REDIRECTS = 5;

    /** An OAuth error, in the protocol's own words. */
    public static class OAuthError extends RuntimeException {
        public final int status;
        public final String code;

        public OAuthError(int status, String code, String description) {
            super(description);
            this.status = status;
            this.code = code;
        }
    }

    /** Where to send the browser next. */
    public record Redirect(String url) {
    }

    /** What the consent page shows. */
    public record RequestView(String app, String returnsTo, String scope, boolean allowed, String reason, String signedInAs) {
    }

    /** One connected app, for My Account. */
    public record ConnectionView(UUID id, String app, String returnsTo, LocalDateTime connectedAt, LocalDateTime lastUsedAt) {
    }

    private final OAuthClientRepository clients;
    private final OAuthConnectionRepository connections;
    private final OAuthGrantRepository grants;
    private final TenantExecutionService tenants;
    private final HoSettingsService settings;
    private final JwtService jwt;
    private final ActivityLogService activityLog;
    private final String issuer;
    private final SecureRandom random = new SecureRandom();

    public McpOAuthService(OAuthClientRepository clients, OAuthConnectionRepository connections, OAuthGrantRepository grants,
                           TenantExecutionService tenants, HoSettingsService settings, JwtService jwt,
                           ActivityLogService activityLog,
                           @Value("${app.mail.public-url:https://mgpsfren.thinkvalleysoftwares.in}") String publicUrl) {
        this.clients = clients;
        this.connections = connections;
        this.grants = grants;
        this.tenants = tenants;
        this.settings = settings;
        this.jwt = jwt;
        this.activityLog = activityLog;
        this.issuer = publicUrl.trim().replaceAll("/+$", "");
    }

    /** The authorization server's name: the site itself. */
    public String issuer() {
        return issuer;
    }

    /** The MCP endpoint, the only audience an MCP token has. */
    public String resource() {
        return issuer + "/api/mcp";
    }

    public String resourceMetadataUrl() {
        return issuer + "/.well-known/oauth-protected-resource/api/mcp";
    }

    // ------------------------------------------------------------------ discovery

    public Map<String, Object> protectedResourceMetadata() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("resource", resource());
        m.put("authorization_servers", List.of(issuer));
        m.put("scopes_supported", List.of(SCOPE));
        m.put("bearer_methods_supported", List.of("header"));
        m.put("resource_name", "Think Valley Academy Franchise Console");
        return m;
    }

    public Map<String, Object> authorizationServerMetadata() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("issuer", issuer);
        m.put("authorization_endpoint", issuer + "/api/oauth/authorize");
        m.put("token_endpoint", issuer + "/api/oauth/token");
        m.put("registration_endpoint", issuer + "/api/oauth/register");
        m.put("scopes_supported", List.of(SCOPE));
        m.put("response_types_supported", List.of("code"));
        m.put("response_modes_supported", List.of("query"));
        m.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
        m.put("token_endpoint_auth_methods_supported", List.of("none"));
        m.put("code_challenge_methods_supported", List.of("S256"));
        m.put("authorization_response_iss_parameter_supported", true);
        return m;
    }

    // ------------------------------------------------------------------ registration (RFC 7591)

    public Map<String, Object> register(Map<String, Object> body) {
        if (body == null) throw new OAuthError(400, "invalid_client_metadata", "Send the client metadata as JSON.");
        Object method = body.get("token_endpoint_auth_method");
        if (method != null && !"none".equals(method))
            throw new OAuthError(400, "invalid_client_metadata", "Only public clients (token_endpoint_auth_method none) can register.");
        if (body.get("grant_types") instanceof List<?> gt
            && !gt.stream().allMatch(g -> "authorization_code".equals(g) || "refresh_token".equals(g)))
            throw new OAuthError(400, "invalid_client_metadata", "Only authorization_code and refresh_token are offered.");
        if (body.get("response_types") instanceof List<?> rt && !rt.stream().allMatch("code"::equals))
            throw new OAuthError(400, "invalid_client_metadata", "Only the code response type is offered.");
        List<String> redirects = new ArrayList<>();
        if (body.get("redirect_uris") instanceof List<?> list) list.forEach(u -> redirects.add(String.valueOf(u)));
        if (redirects.isEmpty() || redirects.size() > MAX_REDIRECTS)
            throw new OAuthError(400, "invalid_redirect_uri", "Give 1 to " + MAX_REDIRECTS + " redirect_uris.");
        for (String r : redirects) {
            if (!redirectAllowed(r)) throw new OAuthError(400, "invalid_redirect_uri",
                "A redirect URI must be https, or http on localhost, without a fragment: " + r);
        }
        String name = cleanName(body.get("client_name"));

        OAuthClient c = new OAuthClient();
        c.id = "mcp_" + secret(18);
        c.name = name;
        c.redirectUris = String.join("\n", redirects);
        tenants.inMaster(() -> {
            if (clients.count() >= MAX_CLIENTS) {
                clients.deleteUnused(LocalDateTime.now().minusDays(1));
                if (clients.count() >= MAX_CLIENTS)
                    throw new OAuthError(400, "invalid_client_metadata", "Too many apps have registered. Try again tomorrow.");
            }
            return clients.save(c);
        });
        log.info("MCP app registered: {} ({})", c.id, name);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("client_id", c.id);
        out.put("client_id_issued_at", System.currentTimeMillis() / 1000);
        out.put("client_name", c.name);
        out.put("redirect_uris", redirects);
        out.put("grant_types", List.of("authorization_code", "refresh_token"));
        out.put("response_types", List.of("code"));
        out.put("token_endpoint_auth_method", "none");
        out.put("scope", SCOPE);
        return out;
    }

    /** https anywhere, or http on the person's own computer (RFC 8252 loopback); never a fragment or user info. */
    static boolean redirectAllowed(String uri) {
        if (uri == null || uri.length() > 500) return false;
        try {
            URI u = new URI(uri);
            if (u.getFragment() != null || u.getUserInfo() != null || u.getHost() == null) return false;
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if ("https".equals(scheme)) return true;
            return "http".equals(scheme) && (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"));
        } catch (Exception e) {
            return false;
        }
    }

    static String cleanName(Object raw) {
        String s = raw == null ? "" : String.valueOf(raw).replaceAll("[\\p{Cntrl}<>]", "").trim();
        if (s.isEmpty()) return "An AI app";
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    // ------------------------------------------------------------------ authorize

    /**
     * Checks the request and parks it for the consent page. Faults in client_id or redirect_uri are shown
     * here (never redirected to an address we can't trust); anything else goes back to the app.
     */
    public Redirect authorize(Map<String, String> p) {
        OAuthClient c = tenants.inMaster(() -> clients.findById(nz(p.get("client_id"))))
            .orElseThrow(() -> new OAuthError(400, "invalid_client", "This app is not registered here. Ask it to connect again."));
        String redirect = p.get("redirect_uri");
        if (redirect == null && c.redirects().size() == 1) redirect = c.redirects().get(0);
        if (redirect == null || !c.redirects().contains(redirect))
            throw new OAuthError(400, "invalid_request", "The return address does not match what this app registered.");
        String state = p.get("state");

        if (!"code".equals(p.get("response_type"))) return back(redirect, state, "unsupported_response_type", "Use response_type=code.");
        String challenge = p.get("code_challenge");
        if (challenge == null || !challenge.matches("[A-Za-z0-9_-]{43,128}"))
            return back(redirect, state, "invalid_request", "PKCE is required: send code_challenge.");
        if (!"S256".equals(p.get("code_challenge_method")))
            return back(redirect, state, "invalid_request", "Use code_challenge_method=S256.");
        String resource = p.get("resource");
        if (resource != null && !sameResource(resource))
            return back(redirect, state, "invalid_target", "This server only signs in to " + resource() + ".");
        if (state != null && state.length() > 500) return back(redirect, null, "invalid_request", "state is too long.");

        String token = secret(24);
        OAuthGrant g = new OAuthGrant();
        g.kind = OAuthGrant.Kind.REQUEST;
        g.tokenHash = hash(token);
        g.clientId = c.id;
        g.redirectUri = redirect;
        g.state = state;
        g.codeChallenge = challenge;
        g.resource = resource();
        g.scope = SCOPE;
        g.expiresAt = LocalDateTime.now().plus(REQUEST_TTL);
        tenants.inMaster(() -> grants.save(g));
        return new Redirect(issuer + "/connect-app?request=" + token);
    }

    /** The consent page's view of a parked request, for the signed-in person. */
    public RequestView request(String token, AuthenticatedUser user) {
        OAuthGrant g = pending(token);
        OAuthClient c = tenants.inMaster(() -> clients.findById(g.clientId)).orElseThrow(this::gone);
        String reason = refusal(user);
        return new RequestView(c.name, hostOf(g.redirectUri), "Read your school's figures: attendance, fees, admissions, "
            + "enquiries and the calendar, as you can see them in the app. It cannot change anything, and it never "
            + "gets children's names.", reason == null, reason, user.getUsername());
    }

    /** The person pressed Allow: a connection, and a one-time code for the app. */
    public Redirect approve(String token, AuthenticatedUser user) {
        String reason = refusal(user);
        if (reason != null) throw new BusinessLogicException(reason);
        OAuthGrant request = pending(token);
        OAuthClient c = tenants.inMaster(() -> clients.findById(request.clientId)).orElseThrow(this::gone);

        OAuthConnection conn = new OAuthConnection();
        conn.clientId = c.id;
        conn.userId = user.getUserId();
        conn.schoolId = user.getSchoolId();
        conn.email = user.getUsername();
        conn.role = user.getRole().name();

        String code = secret(32);
        OAuthGrant g = new OAuthGrant();
        g.kind = OAuthGrant.Kind.CODE;
        g.tokenHash = hash(code);
        g.clientId = c.id;
        g.connectionId = conn.id;
        g.redirectUri = request.redirectUri;
        g.codeChallenge = request.codeChallenge;
        g.resource = request.resource;
        g.scope = request.scope;
        g.expiresAt = LocalDateTime.now().plus(CODE_TTL);

        tenants.inMaster(() -> {
            request.usedAt = LocalDateTime.now();
            grants.save(request);
            connections.save(conn);
            return grants.save(g);
        });
        activityLog.recordByCurrentUser(user.getSchoolId(), "AI_APP_CONNECTED", "AI_APP", conn.id,
            Map.of("app", c.name, "returnsTo", hostOf(request.redirectUri)));
        log.info("MCP app {} connected by user {}", c.id, user.getUserId());

        UriComponentsBuilder to = UriComponentsBuilder.fromUriString(request.redirectUri).queryParam("code", code);
        if (request.state != null) to.queryParam("state", request.state);
        to.queryParam("iss", issuer);
        return new Redirect(to.encode().build().toUriString());
    }

    /** The person pressed Deny. */
    public Redirect deny(String token) {
        OAuthGrant request = pending(token);
        tenants.inMaster(() -> {
            request.usedAt = LocalDateTime.now();
            return grants.save(request);
        });
        return back(request.redirectUri, request.state, "access_denied", "The person did not allow this app.");
    }

    /** Why this person may not connect an outside app, or null. */
    String refusal(AuthenticatedUser user) {
        Map<String, String> s = settings.all();
        if (!"true".equals(s.get("aiExternalClients"))) return "Head office has not allowed outside AI apps to connect.";
        if (user.getRoles().stream().allMatch(r -> r == UserRole.PARENT || r == UserRole.STUDENT))
            return "Outside AI apps are for school staff.";
        if (user.getSchoolId() != null && !AiAssistantService.branchesOf(s.get("aiBranches")).contains(user.getSchoolId()))
            return "Head office has not turned the assistant on for this branch.";
        return null;
    }

    private OAuthGrant pending(String token) {
        OAuthGrant g = tenants.inMaster(() -> grants.findByTokenHash(hash(nz(token))))
            .filter(x -> x.kind == OAuthGrant.Kind.REQUEST)
            .orElseThrow(this::gone);
        if (g.usedAt != null || g.expiresAt.isBefore(LocalDateTime.now())) throw gone();
        return g;
    }

    private ResourceNotFoundException gone() {
        return new ResourceNotFoundException("This connection request has ended. Start again from the AI app.");
    }

    // ------------------------------------------------------------------ token

    public Map<String, Object> token(Map<String, String> p) {
        String type = nz(p.get("grant_type"));
        return switch (type) {
            case "authorization_code" -> exchangeCode(p);
            case "refresh_token" -> refresh(p);
            default -> throw new OAuthError(400, "unsupported_grant_type", "Use authorization_code or refresh_token.");
        };
    }

    private Map<String, Object> exchangeCode(Map<String, String> p) {
        OAuthGrant g = tenants.inMaster(() -> grants.findByTokenHash(hash(nz(p.get("code")))))
            .filter(x -> x.kind == OAuthGrant.Kind.CODE)
            .orElseThrow(() -> new OAuthError(400, "invalid_grant", "Unknown or expired code."));
        if (g.usedAt != null) {
            // A code is good once (RFC 6749 4.1.2): a second try means it leaked, so the connection ends.
            endConnection(g.connectionId, "REUSE");
            throw new OAuthError(400, "invalid_grant", "This code was already used.");
        }
        if (g.expiresAt.isBefore(LocalDateTime.now())) throw new OAuthError(400, "invalid_grant", "The code has expired.");
        if (!g.clientId.equals(p.get("client_id"))) throw new OAuthError(400, "invalid_grant", "The code was issued to another app.");
        if (!g.redirectUri.equals(p.get("redirect_uri"))) throw new OAuthError(400, "invalid_grant", "redirect_uri does not match.");
        if (p.get("resource") != null && !sameResource(p.get("resource")))
            throw new OAuthError(400, "invalid_target", "This server only issues tokens for " + resource() + ".");
        if (!pkceMatches(p.get("code_verifier"), g.codeChallenge))
            throw new OAuthError(400, "invalid_grant", "code_verifier does not match the code_challenge.");
        tenants.inMaster(() -> {
            g.usedAt = LocalDateTime.now();
            return grants.save(g);
        });
        return issue(liveConnection(g.connectionId), g.scope);
    }

    private Map<String, Object> refresh(Map<String, String> p) {
        OAuthGrant g = tenants.inMaster(() -> grants.findByTokenHash(hash(nz(p.get("refresh_token")))))
            .filter(x -> x.kind == OAuthGrant.Kind.REFRESH)
            .orElseThrow(() -> new OAuthError(400, "invalid_grant", "Unknown refresh token. Sign in again."));
        if (g.usedAt != null) {
            // Rotation: each refresh token works once. Seeing one again means a copy exists, so end it all.
            endConnection(g.connectionId, "REUSE");
            throw new OAuthError(400, "invalid_grant", "This refresh token was already used. Sign in again.");
        }
        if (g.expiresAt.isBefore(LocalDateTime.now())) throw new OAuthError(400, "invalid_grant", "Signed out after 30 days. Sign in again.");
        if (!g.clientId.equals(p.get("client_id"))) throw new OAuthError(400, "invalid_grant", "The token was issued to another app.");
        if (p.get("resource") != null && !sameResource(p.get("resource")))
            throw new OAuthError(400, "invalid_target", "This server only issues tokens for " + resource() + ".");
        tenants.inMaster(() -> {
            g.usedAt = LocalDateTime.now();
            return grants.save(g);
        });
        return issue(liveConnection(g.connectionId), g.scope);
    }

    private OAuthConnection liveConnection(UUID id) {
        OAuthConnection c = tenants.inMaster(() -> connections.findById(id))
            .filter(x -> x.revokedAt == null)
            .orElseThrow(() -> new OAuthError(400, "invalid_grant", "This app was disconnected. Sign in again."));
        if (!"true".equals(settings.all().get("aiExternalClients")))
            throw new OAuthError(400, "invalid_grant", "Head office has switched outside AI apps off.");
        return c;
    }

    private Map<String, Object> issue(OAuthConnection c, String scope) {
        UserRole role = UserRole.valueOf(c.role);
        String tenantId = role.isHeadOffice() || c.schoolId == null ? null : c.schoolId.toString();
        String access = jwt.generateMcpToken(c.email, c.userId, c.schoolId, tenantId, c.role, resource(), c.clientId,
            c.id, scope, ACCESS_TTL.toMillis());
        String refresh = "mgr_" + secret(32);
        OAuthGrant r = new OAuthGrant();
        r.kind = OAuthGrant.Kind.REFRESH;
        r.tokenHash = hash(refresh);
        r.clientId = c.clientId;
        r.connectionId = c.id;
        r.resource = resource();
        r.scope = scope;
        r.expiresAt = LocalDateTime.now().plus(REFRESH_TTL);
        tenants.inMaster(() -> {
            c.lastUsedAt = LocalDateTime.now();
            connections.save(c);
            return grants.save(r);
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("access_token", access);
        out.put("token_type", "Bearer");
        out.put("expires_in", ACCESS_TTL.toSeconds());
        out.put("refresh_token", refresh);
        out.put("scope", scope);
        return out;
    }

    static boolean pkceMatches(String verifier, String challenge) {
        if (verifier == null || challenge == null || !verifier.matches("[A-Za-z0-9._~-]{43,128}")) return false;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            String expected = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), challenge.getBytes(StandardCharsets.US_ASCII));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ connections

    /** Is this connection still allowed? Checked on every MCP request with an outside app's token. */
    public boolean isLive(String connectionId) {
        if (connectionId == null) return false;
        UUID id;
        try {
            id = UUID.fromString(connectionId);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!"true".equals(settings.all().get("aiExternalClients"))) return false;
        return tenants.inMaster(() -> connections.findById(id).map(c -> {
            if (c.revokedAt != null) return false;
            if (c.lastUsedAt == null || c.lastUsedAt.isBefore(LocalDateTime.now().minusMinutes(5))) {
                c.lastUsedAt = LocalDateTime.now();
                connections.save(c);
            }
            return true;
        }).orElse(false));
    }

    public List<ConnectionView> connections(AuthenticatedUser user) {
        return tenants.inMaster(() -> {
            List<ConnectionView> out = new ArrayList<>();
            for (OAuthConnection c : connections.findByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(user.getUserId())) {
                OAuthClient app = clients.findById(c.clientId).orElse(null);
                out.add(new ConnectionView(c.id, app == null ? "An AI app" : app.name,
                    app == null || app.redirects().isEmpty() ? "" : hostOf(app.redirects().get(0)), c.createdAt, c.lastUsedAt));
            }
            return out;
        });
    }

    /** The person disconnects one of their apps. */
    public void disconnect(UUID id, AuthenticatedUser user) {
        OAuthConnection c = tenants.inMaster(() -> connections.findById(id))
            .filter(x -> x.userId.equals(user.getUserId()) && x.revokedAt == null)
            .orElseThrow(() -> new ResourceNotFoundException("That app is not connected."));
        endConnection(c.id, "PERSON");
        activityLog.recordByCurrentUser(user.getSchoolId(), "AI_APP_DISCONNECTED", "AI_APP", c.id, Map.of());
    }

    private void endConnection(UUID id, String reason) {
        if (id == null) return;
        tenants.inMaster(() -> {
            connections.findById(id).filter(c -> c.revokedAt == null).ifPresent(c -> {
                c.revokedAt = LocalDateTime.now();
                c.revokedReason = reason;
                connections.save(c);
            });
            return grants.deleteForConnection(id);
        });
        if ("REUSE".equals(reason)) log.warn("MCP connection {} ended: an old code or refresh token was used again", id);
    }

    /** Spent and expired secrets go after a day; apps nobody allowed go after a week. */
    @Scheduled(cron = "0 17 3 * * *")
    public void tidy() {
        tenants.inMaster(() -> {
            int g = grants.deleteExpired(LocalDateTime.now().minusDays(1));
            int c = clients.deleteUnused(LocalDateTime.now().minusDays(7));
            if (g + c > 0) log.info("MCP sign-in tidy: {} old grants, {} unused apps removed", g, c);
            return null;
        });
    }

    // ------------------------------------------------------------------ helpers

    private boolean sameResource(String r) {
        return r != null && r.replaceAll("/+$", "").equals(resource());
    }

    private Redirect back(String redirect, String state, String error, String description) {
        UriComponentsBuilder to = UriComponentsBuilder.fromUriString(redirect)
            .queryParam("error", error).queryParam("error_description", description);
        if (state != null) to.queryParam("state", state);
        to.queryParam("iss", issuer);
        return new Redirect(to.encode().build().toUriString());
    }

    static String hostOf(String uri) {
        try {
            URI u = new URI(uri);
            return u.getPort() > 0 ? u.getHost() + ":" + u.getPort() : u.getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private String secret(int bytes) {
        byte[] b = new byte[bytes];
        random.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String hash(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
