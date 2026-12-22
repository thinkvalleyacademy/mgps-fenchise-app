package com.mgps.tenant;

import com.mgps.access.SecurityTestSupport;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TenantGuardAlsoAllowingTest {
    private final TenantGuard guard = new TenantGuard();
    private final UUID home = UUID.randomUUID(), other = UUID.randomUUID(), stranger = UUID.randomUUID();

    @AfterEach
    void tearDown() { SecurityTestSupport.logout(); }

    @Test
    void widensOnlyWhileRunningAndOnlyForTheNamedBranches() {
        SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, home);
        assertThrows(AccessDeniedException.class, () -> guard.assertSchoolAccessible(other));
        TenantGuard.alsoAllowing(Set.of(home, other), () -> {
            guard.assertSchoolAccessible(other);
            assertThrows(AccessDeniedException.class, () -> guard.assertSchoolAccessible(stranger));
            return null;
        });
        assertThrows(AccessDeniedException.class, () -> guard.assertSchoolAccessible(other));
    }

    @Test
    void forgetsEvenWhenTheActionFails() {
        SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, home);
        assertThrows(IllegalStateException.class, () -> TenantGuard.alsoAllowing(Set.of(other), () -> { throw new IllegalStateException(); }));
        assertThrows(AccessDeniedException.class, () -> guard.assertSchoolAccessible(other));
    }
}
