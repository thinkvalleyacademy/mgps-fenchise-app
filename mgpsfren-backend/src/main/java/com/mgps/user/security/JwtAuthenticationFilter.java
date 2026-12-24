package com.mgps.user.security;

import com.mgps.user.service.AppUserDetailsService;
import com.mgps.user.service.JwtService;
import com.mgps.user.service.TokenRevocationService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final AppUserDetailsService userDetailsService;
    private final TokenRevocationService tokenRevocationService;

    public JwtAuthenticationFilter(JwtService jwtService, AppUserDetailsService userDetailsService,
                                   TokenRevocationService tokenRevocationService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.tokenRevocationService = tokenRevocationService;
    }

    private com.mgps.school.service.SchoolAccessGate accessGate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAccessGate(com.mgps.school.service.SchoolAccessGate accessGate) {
        this.accessGate = accessGate;
    }

    private com.mgps.headoffice.branch.SupportSessionService supportSessions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    public void setSupportSessions(com.mgps.headoffice.branch.SupportSessionService supportSessions) {
        this.supportSessions = supportSessions;
    }

    private com.mgps.mcp.oauth.McpOAuthService mcpOAuth;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    public void setMcpOAuth(com.mgps.mcp.oauth.McpOAuthService mcpOAuth) {
        this.mcpOAuth = mcpOAuth;
    }

    /** The MCP endpoint, the only place an outside app's token opens. */
    static boolean isMcpPath(HttpServletRequest request) {
        return (request.getContextPath() + "/mcp").equals(request.getRequestURI());
    }

    /**
     * An outside AI app's token (step 8): only on /api/mcp, only for this server's MCP endpoint, and only while
     * the person's "Allow" stands. Anything else leaves the request signed out (401 on /mcp, 403 elsewhere).
     */
    private void authenticateMcpApp(String token, HttpServletRequest request) {
        if (mcpOAuth == null || !isMcpPath(request)) return;
        if (!jwtService.extractAudience(token).contains(mcpOAuth.resource())) return;
        String connection = jwtService.extractClaim(token, "conn");
        if (!mcpOAuth.isLive(connection)) return;
        UserDetails userDetails = userDetailsService.loadForToken(jwtService.extractEmail(token), jwtService.extractSchoolIdAsString(token));
        if (userDetails == null || !userDetails.isEnabled()) return;
        if (accessGate != null && userDetails instanceof AuthenticatedUser au
            && au.getSchoolId() != null && !accessGate.isOpen(au.getSchoolId())) return;
        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
            userDetails, null, userDetails.getAuthorities());
        authentication.setDetails(new ExternalApp(jwtService.extractClaim(token, "client_id"), connection));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            String token = authHeader.substring(7);
            if (jwtService.isTokenValid(token)
                && "mcp".equals(jwtService.extractTokenType(token))
                && !tokenRevocationService.isRevoked(jwtService.extractTokenId(token))
                && SecurityContextHolder.getContext().getAuthentication() == null) {
                authenticateMcpApp(token, request);
                filterChain.doFilter(request, response);
                return;
            }
            if (jwtService.isTokenValid(token)
                && "access".equals(jwtService.extractTokenType(token))
                && !tokenRevocationService.isRevoked(jwtService.extractTokenId(token))
                && SecurityContextHolder.getContext().getAuthentication() == null) {
                String supportId = jwtService.extractSupportSessionId(token);
                if (supportId != null) {
                    // Head office's support view (#40): only while its session runs, and only to read.
                    boolean read = com.mgps.headoffice.branch.SupportRules.isRead(request.getMethod());
                    var session = supportSessions == null ? java.util.Optional.<com.mgps.headoffice.branch.SupportSession>empty()
                        : supportSessions.touch(java.util.UUID.fromString(supportId), request.getRequestURI(), read);
                    if (session.isEmpty()) {
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                        response.setContentType("application/json");
                        response.getWriter().write("{\"success\":false,\"message\":\"The support view has ended.\",\"error\":{\"code\":\"SUPPORT_ENDED\",\"message\":\"The support view has ended.\"}}");
                        return;
                    }
                    if (!read) {
                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                        response.setContentType("application/json");
                        response.getWriter().write("{\"success\":false,\"message\":\"Support view is read-only. Nothing was changed.\",\"error\":{\"code\":\"SUPPORT_READ_ONLY\",\"message\":\"Support view is read-only. Nothing was changed.\"}}");
                        return;
                    }
                    AuthenticatedUser au = userDetailsService.supportUser(jwtService.extractEmail(token),
                        jwtService.extractUserId(token), session.get().getSchoolId());
                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(au, null, au.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    filterChain.doFilter(request, response);
                    return;
                }
                String email = jwtService.extractEmail(token);
                UserDetails userDetails = userDetailsService.loadForToken(email, jwtService.extractSchoolIdAsString(token));
                if (userDetails == null || !userDetails.isEnabled()) {
                    // Switched off since the token was issued (or their access to this branch was removed, #63).
                    filterChain.doFilter(request, response);
                    return;
                }
                if (accessGate != null && userDetails instanceof AuthenticatedUser au
                    && au.getSchoolId() != null && !accessGate.isOpen(au.getSchoolId())) {
                    // The branch was suspended or closed after this token was issued (#43).
                    filterChain.doFilter(request, response);
                    return;
                }
                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    userDetails, null, userDetails.getAuthorities());
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        }

        filterChain.doFilter(request, response);
    }
}
