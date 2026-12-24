package com.mgps.user.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Marks a sign-in that came from an outside AI app through MCP sign-in (step 8), kept as the authentication's
 * details. Tools read it to leave children's names out: they would leave this server for another company's model.
 */
public record ExternalApp(String clientId, String connectionId) {

    public static boolean isCurrent() {
        return of(SecurityContextHolder.getContext().getAuthentication());
    }

    public static boolean of(Authentication auth) {
        return auth != null && auth.getDetails() instanceof ExternalApp;
    }
}
