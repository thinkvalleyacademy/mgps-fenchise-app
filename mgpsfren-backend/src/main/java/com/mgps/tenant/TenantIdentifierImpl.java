package com.mgps.tenant;

import com.mgps.user.service.JwtService;
import com.mgps.user.entity.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Resolves the tenant that owns the current request.
 *
 * Security model:
 * <ol>
 *   <li><b>Control-plane endpoints</b> always run against master and never
 *       inherit tenant context from client-controlled input.</li>
 *   <li><b>Authenticated requests</b> take their tenant exclusively from the
 *       signed JWT. The {@code X-Tenant-Id} header and the subdomain are
 *       ignored, because both are attacker-controlled. The single exception is
 *       a SUPER_ADMIN, who may explicitly target one tenant via the header.</li>
 *   <li><b>Anonymous requests</b> may only use the header/subdomain on the small
 *       allow-list of endpoints that genuinely need tenant context before a
 *       token exists.</li>
 * </ol>
 *
 * Anything else fails closed with {@link TenantResolutionException} rather than
 * falling back to the master datasource.
 */
@Component
public class TenantIdentifierImpl implements TenantIdentifier {

    private static final Logger log = LoggerFactory.getLogger(TenantIdentifierImpl.class);

    private final JwtService jwtService;

    private static final String TENANT_HEADER = "X-Tenant-Id";
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    /** Sentinel meaning "this principal is global, stay on master". */
    private static final String MASTER = "MASTER";
    private static final String HEAD_OFFICE = "HEAD_OFFICE";

    /**
     * Endpoints reachable without a token that still need tenant context.
     * Everything not listed here gets no tenant when unauthenticated.
     */
    private static final Set<String> ANONYMOUS_TENANT_ENDPOINTS = Set.of(
        "/enquiries"
    );

    /**
     * Leading host labels that are part of a deployment's own hostname rather
     * than a school code, e.g. {@code www.mothersgoose.in} or
     * {@code mgpsfren.thinkvalleysoftwares.in}. Anonymous requests from these
     * hosts stay on master instead of being routed to a non-existent tenant.
     */
    private final Set<String> ignoredSubdomains;

    public TenantIdentifierImpl(JwtService jwtService) {
        this(jwtService, "www,api,mgpsfren");
    }

    @org.springframework.beans.factory.annotation.Autowired
    public TenantIdentifierImpl(JwtService jwtService,
                                @Value("${app.tenant.ignored-subdomains:www,api,mgpsfren}") String ignoredSubdomains) {
        this.jwtService = jwtService;
        this.ignoredSubdomains = Arrays.stream(ignoredSubdomains == null ? new String[0] : ignoredSubdomains.split(","))
            .map(String::trim)
            .map(String::toLowerCase)
            .filter(v -> !v.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public String resolveTenant(HttpServletRequest request) {
        String path = normalizePath(request.getRequestURI());

        // Global control-plane endpoints must never inherit tenant context.
        if (isMasterEndpoint(path)) {
            return null;
        }

        String authHeader = request.getHeader(AUTHORIZATION_HEADER);
        boolean hasBearer = authHeader != null && authHeader.startsWith(BEARER_PREFIX);

        if (hasBearer) {
            return resolveForAuthenticatedRequest(request, authHeader.substring(BEARER_PREFIX.length()).trim(), path);
        }

        // Anonymous request: only a narrow allow-list may pick a tenant.
        if (!isAnonymousTenantEndpoint(path)) {
            log.debug("Anonymous request to non-tenant endpoint, staying on master: {}", path);
            return null;
        }

        String fromHeader = resolveFromHeader(request);
        if (fromHeader != null) {
            log.debug("Anonymous tenant resolved from header: {}", fromHeader);
            return fromHeader;
        }

        String fromSubdomain = resolveFromSubdomain(request);
        if (fromSubdomain != null) {
            log.debug("Anonymous tenant resolved from subdomain: {}", fromSubdomain);
            return fromSubdomain;
        }

        return null;
    }

    /**
     * For a request carrying a bearer token the token is the only trusted
     * source of tenant identity.
     */
    private String resolveForAuthenticatedRequest(HttpServletRequest request, String token, String path) {
        String tenantFromToken = resolveFromToken(token, path);

        if (tenantFromToken == null) {
            // Token is absent/expired/forged/not an access token. Do NOT fall back
            // to the header or subdomain: that was the cross-tenant escape hatch.
            // Stay on master with no tenant; the security filter chain rejects the
            // request before it can touch any data.
            log.debug("Bearer token present but unusable for tenant resolution: {}", path);
            return null;
        }

        if (HEAD_OFFICE.equals(tenantFromToken)) {
            // Head-office staff work on master and may not pick a tenant with the header:
            // a regional manager is limited to their branches, checked per request by TenantGuard.
            return null;
        }

        if (MASTER.equals(tenantFromToken)) {
            // Superadmins work on master. They no longer pick a branch with the X-Tenant-Id header: that was
            // unaudited access to a branch's data. A branch is opened only through a support view, which needs a
            // reason, is logged, tells the branch and can only read (#40).
            if (resolveFromHeader(request) != null) {
                log.warn("Ignored X-Tenant-Id from a superadmin token; use a support view [{}]", path);
            }
            return null;
        }

        return tenantFromToken;
    }

    private String normalizePath(String requestUri) {
        if (requestUri == null) {
            return "";
        }
        return requestUri.startsWith("/api/")
            ? requestUri.substring("/api".length())
            : requestUri;
    }

    private boolean isMasterEndpoint(String path) {
        return path.endsWith("/auth/login")
            || path.endsWith("/auth/login/2fa")
            || path.endsWith("/auth/refresh")
            || path.endsWith("/auth/password/link-status")
            || path.endsWith("/auth/password/set")
            || path.endsWith("/auth/password/forgot")
            || path.contains("/setup/")
            || path.startsWith("/head-office/")
            || path.equals("/schools")
            || path.startsWith("/schools/")
            || path.equals("/subscription-plans")
            || path.startsWith("/subscription-plans/")
            || path.startsWith("/billing/");
    }

    private boolean isAnonymousTenantEndpoint(String path) {
        return ANONYMOUS_TENANT_ENDPOINTS.stream()
            .anyMatch(allowed -> path.equals(allowed) || path.startsWith(allowed + "/"));
    }

    /**
     * Extract tenant from X-Tenant-Id header.
     */
    private String resolveFromHeader(HttpServletRequest request) {
        String tenantId = request.getHeader(TENANT_HEADER);
        if (tenantId != null && !tenantId.isBlank()) {
            return tenantId.toLowerCase().trim();
        }
        return null;
    }

    /**
     * Extract the tenant, or the {@code MASTER} sentinel, from a signed JWT.
     *
     * @return the tenant id, {@code MASTER} for superadmins, or {@code null}
     *         when the token cannot be trusted to carry tenant identity.
     */
    private String resolveFromToken(String token, String path) {
        if (token.isBlank()) {
            return null;
        }

        try {
            // Only access tokens grant context. A refresh token replayed as a
            // bearer credential must not select a datasource. An outside AI app's
            // token (type "mcp", step 8) counts on the MCP endpoint only.
            String type = jwtService.isTokenValid(token) ? jwtService.extractTokenType(token) : null;
            boolean usable = "access".equals(type) || ("mcp".equals(type) && "/mcp".equals(path));
            if (!usable) {
                return null;
            }

            String role = jwtService.extractRole(token);
            if (UserRole.SUPER_ADMIN.name().equals(role)) {
                return MASTER;
            }
            if (isHeadOfficeRole(role)) {
                return HEAD_OFFICE;
            }

            String tenantId = jwtService.extractTenantId(token);
            if (tenantId != null && !tenantId.isBlank()) {
                return tenantId.toLowerCase().trim();
            }

            String schoolId = jwtService.extractSchoolIdAsString(token);
            if (schoolId != null && !schoolId.isBlank()) {
                return schoolId.toLowerCase().trim();
            }

            // A non-superadmin with no tenant claim has nowhere legitimate to go.
            // Previously this fell through to the header and then to master,
            // handing tenant users the control-plane database.
            throw new TenantResolutionException(
                "Authenticated principal has no tenant assigned; refusing to fall back to master");
        } catch (TenantResolutionException ex) {
            throw ex;
        } catch (Exception ex) {
            log.debug("Could not resolve tenant from JWT", ex);
            return null;
        }
    }

    /**
     * Extract tenant from subdomain (school1.smsapp.com -> school1).
     */
    private String resolveFromSubdomain(HttpServletRequest request) {
        String serverName = request.getServerName();

        if (serverName == null || serverName.contains("localhost") || isIpAddress(serverName)) {
            return null;
        }

        String[] parts = serverName.split("\\.");
        if (parts.length >= 3) {
            String candidate = parts[0].toLowerCase();
            return ignoredSubdomains.contains(candidate) ? null : candidate;
        }

        return null;
    }

    private boolean isIpAddress(String serverName) {
        return serverName.matches("\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
    }

    /** Head-office staff below the super admin also work in the master database. */
    private static boolean isHeadOfficeRole(String role) {
        if (role == null) {
            return false;
        }
        try {
            return UserRole.valueOf(role).isHeadOffice();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
