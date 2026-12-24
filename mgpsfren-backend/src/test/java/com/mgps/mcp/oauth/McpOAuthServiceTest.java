package com.mgps.mcp.oauth;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.headoffice.settings.HoSettingsService;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.service.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The whole MCP sign-in flow against in-memory tables: register, consent, code + PKCE, refresh rotation, reuse. */
class McpOAuthServiceTest {

    private static final UUID SON = UUID.randomUUID();
    private static final String REDIRECT = "http://127.0.0.1:33418/callback";
    // RFC 7636 style pair: challenge = BASE64URL(SHA256(verifier)).
    private static final String VERIFIER = "dBjftJeZ4CVP-mJ92K1qA8xqGjLzRLYQZ4dGR_8RWAw";
    private static final String CHALLENGE = "fJ4-CxQ_Osmmp-Eda-0foAz6tab2vRDwGjqPH28ns0I";

    private final Map<String, OAuthClient> clientRows = new HashMap<>();
    private final Map<UUID, OAuthConnection> connectionRows = new HashMap<>();
    private final Map<UUID, OAuthGrant> grantRows = new HashMap<>();
    private final Map<String, String> settingValues = new HashMap<>();
    private JwtService jwt;
    private McpOAuthService oauth;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        OAuthClientRepository clients = mock(OAuthClientRepository.class);
        when(clients.save(any())).thenAnswer(i -> { OAuthClient c = i.getArgument(0); clientRows.put(c.id, c); return c; });
        when(clients.findById(any())).thenAnswer(i -> Optional.ofNullable(clientRows.get(i.<String>getArgument(0))));
        when(clients.count()).thenAnswer(i -> (long) clientRows.size());

        OAuthConnectionRepository connections = mock(OAuthConnectionRepository.class);
        when(connections.save(any())).thenAnswer(i -> { OAuthConnection c = i.getArgument(0); connectionRows.put(c.id, c); return c; });
        when(connections.findById(any())).thenAnswer(i -> Optional.ofNullable(connectionRows.get(i.<UUID>getArgument(0))));
        when(connections.findByUserIdAndRevokedAtIsNullOrderByCreatedAtDesc(any())).thenAnswer(i -> connectionRows.values().stream()
            .filter(c -> c.userId.equals(i.getArgument(0)) && c.revokedAt == null).toList());

        OAuthGrantRepository grants = mock(OAuthGrantRepository.class);
        when(grants.save(any())).thenAnswer(i -> { OAuthGrant g = i.getArgument(0); grantRows.put(g.id, g); return g; });
        when(grants.findByTokenHash(any())).thenAnswer(i -> grantRows.values().stream()
            .filter(g -> g.tokenHash.equals(i.getArgument(0))).findFirst());
        when(grants.deleteForConnection(any())).thenAnswer(i -> {
            int before = grantRows.size();
            grantRows.values().removeIf(g -> i.getArgument(0).equals(g.connectionId));
            return before - grantRows.size();
        });

        TenantExecutionService tenants = mock(TenantExecutionService.class);
        when(tenants.inMaster(any(Supplier.class))).thenAnswer(i -> ((Supplier<?>) i.getArgument(0)).get());

        HoSettingsService settings = mock(HoSettingsService.class);
        when(settings.all()).thenAnswer(i -> new HashMap<>(settingValues));
        settingValues.put("aiExternalClients", "true");
        settingValues.put("aiBranches", SON.toString());

        jwt = new JwtService("a-test-secret-that-is-long-enough-for-hmac-sha256", 900_000, 86_400_000);
        oauth = new McpOAuthService(clients, connections, grants, tenants, settings, jwt, mock(ActivityLogService.class),
            "https://school.example.org/");
    }

    private static AuthenticatedUser user(UserRole role, UUID school) {
        AppUser u = new AppUser();
        u.setId(UUID.randomUUID());
        u.setEmail("teacher@example.org");
        u.setPasswordHash("x");
        u.setRole(role);
        u.setSchoolId(school);
        u.setStatus(UserStatus.ACTIVE);
        return new AuthenticatedUser(u, List.of());
    }

    private String register() {
        return (String) oauth.register(Map.of("client_name", "Test client", "redirect_uris", List.of(REDIRECT),
            "token_endpoint_auth_method", "none")).get("client_id");
    }

    private Map<String, String> authorizeParams(String clientId) {
        Map<String, String> p = new HashMap<>();
        p.put("response_type", "code");
        p.put("client_id", clientId);
        p.put("redirect_uri", REDIRECT);
        p.put("code_challenge", CHALLENGE);
        p.put("code_challenge_method", "S256");
        p.put("state", "xyz");
        p.put("resource", "https://school.example.org/api/mcp");
        return p;
    }

    private static Map<String, String> query(String url) {
        Map<String, String> out = new HashMap<>();
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().forEach((k, v) -> out.put(k, v.get(0)));
        return out;
    }

    /** Register, park, allow: the code the app receives. */
    private String code(String clientId, AuthenticatedUser who) {
        String consent = oauth.authorize(authorizeParams(clientId)).url();
        assertTrue(consent.startsWith("https://school.example.org/connect-app?request="), consent);
        String request = query(consent).get("request");
        McpOAuthService.RequestView view = oauth.request(request, who);
        assertTrue(view.allowed());
        assertEquals("Test client", view.app());
        assertEquals("127.0.0.1:33418", view.returnsTo());
        Map<String, String> back = query(oauth.approve(request, who).url());
        assertEquals("xyz", back.get("state"));
        assertEquals("https://school.example.org", back.get("iss"));
        return back.get("code");
    }

    private Map<String, Object> exchange(String clientId, String code, String verifier) {
        return oauth.token(Map.of("grant_type", "authorization_code", "client_id", clientId, "code", code,
            "redirect_uri", REDIRECT, "code_verifier", verifier, "resource", "https://school.example.org/api/mcp"));
    }

    @Test
    void discoveryNamesTheSiteAndItsMcpEndpoint() {
        assertEquals("https://school.example.org/api/mcp", oauth.protectedResourceMetadata().get("resource"));
        assertEquals(List.of("https://school.example.org"), oauth.protectedResourceMetadata().get("authorization_servers"));
        assertEquals("https://school.example.org/api/oauth/token", oauth.authorizationServerMetadata().get("token_endpoint"));
        assertEquals(List.of("S256"), oauth.authorizationServerMetadata().get("code_challenge_methods_supported"));
    }

    @Test
    void theAppGetsAnMcpOnlyTokenForTheCodeAndItsVerifier() {
        String clientId = register();
        AuthenticatedUser teacher = user(UserRole.TEACHER, SON);
        String code = code(clientId, teacher);

        McpOAuthService.OAuthError wrong = assertThrows(McpOAuthService.OAuthError.class,
            () -> exchange(clientId, code, "x".repeat(43)));
        assertEquals("invalid_grant", wrong.code);

        Map<String, Object> tokens = exchange(clientId, code, VERIFIER);
        String access = (String) tokens.get("access_token");
        assertEquals("Bearer", tokens.get("token_type"));
        assertEquals(3600L, tokens.get("expires_in"));
        assertEquals("mcp", jwt.extractTokenType(access));
        assertEquals(Set.of("https://school.example.org/api/mcp"), jwt.extractAudience(access));
        assertEquals(SON.toString(), jwt.extractTenantId(access));
        assertEquals(clientId, jwt.extractClaim(access, "client_id"));
        assertTrue(oauth.isLive(jwt.extractClaim(access, "conn")));
        assertEquals(1, oauth.connections(teacher).size());
    }

    @Test
    void aCodeUsedTwiceEndsTheConnection() {
        String clientId = register();
        String code = code(clientId, user(UserRole.TEACHER, SON));
        String conn = jwt.extractClaim((String) exchange(clientId, code, VERIFIER).get("access_token"), "conn");

        McpOAuthService.OAuthError again = assertThrows(McpOAuthService.OAuthError.class, () -> exchange(clientId, code, VERIFIER));
        assertEquals("invalid_grant", again.code);
        assertFalse(oauth.isLive(conn));
        assertEquals("REUSE", connectionRows.get(UUID.fromString(conn)).revokedReason);
    }

    @Test
    void refreshTokensRotateAndAnOldOneComingBackEndsEverything() {
        String clientId = register();
        Map<String, Object> first = exchange(clientId, code(clientId, user(UserRole.SCHOOL_ADMIN, SON)), VERIFIER);
        String conn = jwt.extractClaim((String) first.get("access_token"), "conn");

        Map<String, Object> second = oauth.token(Map.of("grant_type", "refresh_token", "client_id", clientId,
            "refresh_token", (String) first.get("refresh_token")));
        assertNotEquals(first.get("refresh_token"), second.get("refresh_token"));
        assertTrue(oauth.isLive(conn));

        // The first refresh token again: a copy exists somewhere.
        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.token(Map.of("grant_type", "refresh_token",
            "client_id", clientId, "refresh_token", (String) first.get("refresh_token"))));
        assertFalse(oauth.isLive(conn));
        // ...and the newest one is gone with it.
        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.token(Map.of("grant_type", "refresh_token",
            "client_id", clientId, "refresh_token", (String) second.get("refresh_token"))));
    }

    @Test
    void thePersonCanDisconnectAnApp() {
        String clientId = register();
        AuthenticatedUser teacher = user(UserRole.TEACHER, SON);
        Map<String, Object> tokens = exchange(clientId, code(clientId, teacher), VERIFIER);
        String conn = jwt.extractClaim((String) tokens.get("access_token"), "conn");

        assertThrows(RuntimeException.class, () -> oauth.disconnect(UUID.fromString(conn), user(UserRole.TEACHER, SON)));
        oauth.disconnect(UUID.fromString(conn), teacher);
        assertFalse(oauth.isLive(conn));
        assertTrue(oauth.connections(teacher).isEmpty());
        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.token(Map.of("grant_type", "refresh_token",
            "client_id", clientId, "refresh_token", (String) tokens.get("refresh_token"))));
    }

    @Test
    void headOfficeDecidesWhetherOutsideAppsMayConnect() {
        String clientId = register();
        Map<String, Object> tokens = exchange(clientId, code(clientId, user(UserRole.TEACHER, SON)), VERIFIER);
        String conn = jwt.extractClaim((String) tokens.get("access_token"), "conn");

        settingValues.put("aiExternalClients", "false");
        assertFalse(oauth.isLive(conn), "switching it off stops connected apps at once");
        String request = query(oauth.authorize(authorizeParams(clientId)).url()).get("request");
        assertFalse(oauth.request(request, user(UserRole.TEACHER, SON)).allowed());
        assertThrows(BusinessLogicException.class, () -> oauth.approve(request, user(UserRole.TEACHER, SON)));
    }

    @Test
    void parentsAndOtherBranchesAreRefused() {
        assertEquals("Outside AI apps are for school staff.", oauth.refusal(user(UserRole.PARENT, SON)));
        assertEquals("Head office has not turned the assistant on for this branch.",
            oauth.refusal(user(UserRole.TEACHER, UUID.randomUUID())));
        assertNull(oauth.refusal(user(UserRole.HO_READONLY, null)));
    }

    @Test
    void denySendsTheAppAway() {
        String clientId = register();
        String request = query(oauth.authorize(authorizeParams(clientId)).url()).get("request");
        Map<String, String> back = query(oauth.deny(request).url());
        assertEquals("access_denied", back.get("error"));
        assertEquals("xyz", back.get("state"));
        assertThrows(RuntimeException.class, () -> oauth.approve(request, user(UserRole.TEACHER, SON)), "a request is answered once");
    }

    @Test
    void authorizeChecksTheAppBeforeSendingAnyoneAnywhere() {
        String clientId = register();
        Map<String, String> unknown = authorizeParams("mcp_nobody");
        assertEquals("invalid_client", assertThrows(McpOAuthService.OAuthError.class, () -> oauth.authorize(unknown)).code);

        Map<String, String> elsewhere = authorizeParams(clientId);
        elsewhere.put("redirect_uri", "https://evil.example.net/cb");
        assertEquals("invalid_request", assertThrows(McpOAuthService.OAuthError.class, () -> oauth.authorize(elsewhere)).code);

        Map<String, String> noPkce = authorizeParams(clientId);
        noPkce.remove("code_challenge");
        assertEquals("invalid_request", query(oauth.authorize(noPkce).url()).get("error"));

        Map<String, String> plain = authorizeParams(clientId);
        plain.put("code_challenge_method", "plain");
        assertEquals("invalid_request", query(oauth.authorize(plain).url()).get("error"));

        Map<String, String> otherResource = authorizeParams(clientId);
        otherResource.put("resource", "https://other.example.org/mcp");
        assertEquals("invalid_target", query(oauth.authorize(otherResource).url()).get("error"));
    }

    @Test
    void onlyPublicClientsWithSafeRedirectsRegister() {
        assertTrue(McpOAuthService.redirectAllowed("https://claude.ai/api/mcp/auth_callback"));
        assertTrue(McpOAuthService.redirectAllowed("http://localhost:7777/oauth/callback"));
        assertTrue(McpOAuthService.redirectAllowed("http://127.0.0.1:5000/cb"));
        assertFalse(McpOAuthService.redirectAllowed("http://evil.example.net/cb"));
        assertFalse(McpOAuthService.redirectAllowed("https://claude.ai/cb#frag"));
        assertFalse(McpOAuthService.redirectAllowed("https://user@claude.ai/cb"));
        assertFalse(McpOAuthService.redirectAllowed("javascript:alert(1)"));

        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.register(Map.of("redirect_uris", List.of(REDIRECT),
            "token_endpoint_auth_method", "client_secret_basic")));
        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.register(Map.of("redirect_uris", List.of("http://evil.example.net/cb"))));
        assertThrows(McpOAuthService.OAuthError.class, () -> oauth.register(Map.of("redirect_uris", List.of())));
        assertEquals("An AI app", McpOAuthService.cleanName("   "));
        assertEquals("script", McpOAuthService.cleanName("<script>"));
    }

    @Test
    void pkceIsSha256Only() {
        assertTrue(McpOAuthService.pkceMatches(VERIFIER, CHALLENGE));
        assertFalse(McpOAuthService.pkceMatches(CHALLENGE, CHALLENGE));
        assertFalse(McpOAuthService.pkceMatches(null, CHALLENGE));
        assertFalse(McpOAuthService.pkceMatches("short", CHALLENGE));
    }
}
