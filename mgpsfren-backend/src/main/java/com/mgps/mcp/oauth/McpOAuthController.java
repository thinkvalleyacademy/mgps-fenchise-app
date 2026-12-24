package com.mgps.mcp.oauth;

import com.mgps.common.dto.ApiResponse;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * MCP sign-in endpoints (step 8). Discovery, registration, authorize and token are public, as OAuth needs;
 * the consent and connected-apps endpoints need the person's normal app sign-in.
 *
 * <p>nginx sends {@code /.well-known/oauth-*} on the site's root to {@code /api/.well-known/...} here.
 */
@RestController
public class McpOAuthController {

    private final McpOAuthService oauth;

    public McpOAuthController(McpOAuthService oauth) {
        this.oauth = oauth;
    }

    // ---- discovery (RFC 9728, RFC 8414)

    @GetMapping({"/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/api/mcp"})
    public ResponseEntity<Map<String, Object>> protectedResource() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofHours(1)))
            .body(oauth.protectedResourceMetadata());
    }

    @GetMapping({"/.well-known/oauth-authorization-server", "/.well-known/oauth-authorization-server/api/mcp"})
    public ResponseEntity<Map<String, Object>> authorizationServer() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(java.time.Duration.ofHours(1)))
            .body(oauth.authorizationServerMetadata());
    }

    // ---- the OAuth endpoints

    @PostMapping(value = "/oauth/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> register(@RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(oauth.register(body));
    }

    @GetMapping("/oauth/authorize")
    public ResponseEntity<String> authorize(@RequestParam Map<String, String> params) {
        try {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(oauth.authorize(params).url())).build();
        } catch (McpOAuthService.OAuthError e) {
            // Nowhere safe to send the browser back to: say so on a page of our own.
            String page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>Can't connect</title></head>"
                + "<body style=\"font-family:system-ui;max-width:32rem;margin:4rem auto;padding:0 1rem\">"
                + "<h1>This app can't connect</h1><p>" + HtmlUtils.htmlEscape(e.getMessage()) + "</p></body></html>";
            return ResponseEntity.status(e.status).contentType(MediaType.TEXT_HTML).body(page);
        }
    }

    @PostMapping(value = "/oauth/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Map<String, Object>> token(@RequestParam MultiValueMap<String, String> form) {
        Map<String, String> p = new HashMap<>();
        form.forEach((k, v) -> {
            // A repeated parameter is an error in OAuth; refuse instead of picking one.
            if (v.size() > 1) throw new McpOAuthService.OAuthError(400, "invalid_request", k + " was sent more than once.");
            p.put(k, v.isEmpty() ? null : v.get(0));
        });
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.PRAGMA, "no-cache").body(oauth.token(p));
    }

    @ExceptionHandler(McpOAuthService.OAuthError.class)
    public ResponseEntity<Map<String, Object>> oauthError(McpOAuthService.OAuthError e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", e.code);
        body.put("error_description", e.getMessage());
        return ResponseEntity.status(e.status).cacheControl(CacheControl.noStore()).body(body);
    }

    // ---- the consent page (the person's own sign-in)

    @GetMapping("/oauth/requests/{token}")
    public ResponseEntity<ApiResponse<?>> request(@PathVariable String token, @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(ApiResponse.success(oauth.request(token, user), "Connection request"));
    }

    @PostMapping("/oauth/requests/{token}/approve")
    public ResponseEntity<ApiResponse<?>> approve(@PathVariable String token, @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(ApiResponse.success(oauth.approve(token, user), "Allowed"));
    }

    @PostMapping("/oauth/requests/{token}/deny")
    public ResponseEntity<ApiResponse<?>> deny(@PathVariable String token) {
        return ResponseEntity.ok(ApiResponse.success(oauth.deny(token), "Denied"));
    }

    // ---- My Account: connected apps

    @GetMapping("/oauth/connections")
    public ResponseEntity<ApiResponse<?>> connections(@AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(ApiResponse.success(oauth.connections(user), "Connected apps"));
    }

    @DeleteMapping("/oauth/connections/{id}")
    public ResponseEntity<ApiResponse<?>> disconnect(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser user) {
        oauth.disconnect(id, user);
        return ResponseEntity.ok(ApiResponse.success(null, "Disconnected"));
    }
}
