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

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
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
