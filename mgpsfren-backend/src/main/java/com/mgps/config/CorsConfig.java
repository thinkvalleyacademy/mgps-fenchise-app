package com.mgps.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * CORS Configuration for frontend communication
 */
@Configuration
public class CorsConfig {

    private static final Logger log = LoggerFactory.getLogger(CorsConfig.class);

    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .map(CorsConfig::normalizeOrigin)
            .filter(s -> !s.isEmpty())
            .distinct()
            .toList();

        log.debug("CORS raw allowed-origins setting: {}", allowedOrigins);
        log.debug("CORS normalized allowed-origin patterns: {}", origins);

        configuration.setAllowedOriginPatterns(origins);
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);
        
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        // MCP sign-in (step 8): browser-based MCP clients on any origin may discover, register, get tokens and
        // call /mcp. None of these use cookies (credentials off); /mcp needs a bearer token anyway.
        CorsConfiguration open = new CorsConfiguration();
        open.setAllowedOriginPatterns(List.of("*"));
        open.setAllowedMethods(Arrays.asList("GET", "POST", "DELETE", "OPTIONS"));
        open.setAllowedHeaders(Arrays.asList("*"));
        open.setExposedHeaders(Arrays.asList("Mcp-Session-Id", "Mcp-Protocol-Version", "WWW-Authenticate"));
        open.setAllowCredentials(false);
        open.setMaxAge(3600L);
        for (String path : List.of("/.well-known/**", "/oauth/register", "/oauth/token", "/mcp")) {
            source.registerCorsConfiguration(path, open);
        }
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    private static String normalizeOrigin(String origin) {
        if (origin == null) {
            return "";
        }

        String trimmed = origin.trim();
        if (trimmed.isEmpty() || "*".equals(trimmed)) {
            return trimmed;
        }

        return trimmed.replaceAll("/+$", "");
    }
}
