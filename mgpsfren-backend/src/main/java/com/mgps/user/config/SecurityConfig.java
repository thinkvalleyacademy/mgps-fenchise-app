package com.mgps.user.config;

import com.mgps.user.security.JwtAuthenticationFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    private final String mcpResourceMetadata;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          @org.springframework.beans.factory.annotation.Value("${app.mail.public-url:https://mgpsfren.thinkvalleysoftwares.in}") String publicUrl) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.mcpResourceMetadata = publicUrl.trim().replaceAll("/+$", "") + "/.well-known/oauth-protected-resource/api/mcp";
    }

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            // SAMEORIGIN so uploaded timetable PDFs can be shown inline in the app.
            .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
            .cors(Customizer.withDefaults())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Truly public: health probes, the credential endpoints themselves,
                // first-run superadmin bootstrap, and the public enquiry form.
                .requestMatchers(
                    "/health/**",
                    "/actuator/health",
                    "/actuator/info",
                    // Scraped by Prometheus over the internal Docker network only;
                    // nginx-proxy refuses /api/actuator/* (except health) from outside.
                    "/actuator/prometheus"
                ).permitAll()
                .requestMatchers(
                    "/auth/login",
                    "/auth/login/2fa",
                    "/auth/refresh",
                    "/auth/logout",
                    // One-time set-password links (the token is the credential).
                    "/auth/password/link-status",
                    "/auth/password/set",
                    "/auth/password/forgot"
                ).permitAll()
                .requestMatchers("/setup/superadmin").permitAll()
                // MCP sign-in for outside AI apps (step 8): discovery, registration, authorize and token are
                // public by the OAuth spec; the consent and connected-apps endpoints need a normal sign-in.
                .requestMatchers(HttpMethod.GET, "/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/**",
                    "/.well-known/oauth-authorization-server", "/.well-known/oauth-authorization-server/**",
                    "/oauth/authorize").permitAll()
                .requestMatchers(HttpMethod.POST, "/oauth/register", "/oauth/token").permitAll()
                // API docs. Disabled entirely in prod unless SPRINGDOC_ENABLED=true
                // (see application-prod.yml); the spec lists routes, never data.
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers(HttpMethod.POST, "/enquiries").permitAll()
                // The website's branch picker: names and cities of active branches only.
                .requestMatchers(HttpMethod.GET, "/enquiries/branches").permitAll()
                // Plain <img> tags can't send an Authorization header; see the
                // comment on FileStorageController.download for the tradeoff.
                .requestMatchers(HttpMethod.GET, "/files/**").permitAll()
                // Everything else requires a token. The previous permitAll block
                // ("public endpoints for testing") exposed every school, user and
                // enquiry across all tenants to unauthenticated callers.
                .anyRequest().authenticated()
            )
            // Signed out on /mcp: 401 with where to sign in (RFC 9728), so an MCP client can start OAuth.
            // Everywhere else stays the app's plain 403.
            .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> {
                if (("/mcp").equals(request.getServletPath()) || (request.getContextPath() + "/mcp").equals(request.getRequestURI())) {
                    String auth = request.getHeader(HttpHeaders.AUTHORIZATION);
                    String error = auth != null && auth.startsWith("Bearer ") ? ", error=\"invalid_token\"" : "";
                    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer resource_metadata=\"" + mcpResourceMetadata
                        + "\", scope=\"mcp:read\"" + error);
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"unauthorized\",\"error_description\":\"Sign in to use the school's MCP tools.\"}");
                    return;
                }
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "Access Denied");
            }))
            .addFilterBefore(corsDebugFilter(), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public OncePerRequestFilter corsDebugFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain) throws ServletException, java.io.IOException {
                String origin = request.getHeader(HttpHeaders.ORIGIN);
                if (origin != null) {
                    log.debug("CORS debug: method={}, path={}, origin={}", request.getMethod(), request.getRequestURI(), origin);
                }
                filterChain.doFilter(request, response);
            }
        };
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }
}
