package com.mgps.access;

import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

/** Puts a logged-in user of a given role on the current thread for service tests. */
public final class SecurityTestSupport {
    private SecurityTestSupport() {
    }

    public static AppUser loginAs(UserRole role, UUID schoolId) {
        AppUser user = new AppUser();
        user.setId(UUID.randomUUID());
        user.setSchoolId(schoolId);
        user.setRole(role);
        user.setEmail(role.name().toLowerCase() + "@school.test");
        user.setPasswordHash("x");
        user.setStatus(UserStatus.ACTIVE);
        AuthenticatedUser principal = new AuthenticatedUser(user, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        return user;
    }

    public static void logout() {
        SecurityContextHolder.clearContext();
    }
}
