package com.mgps.headoffice;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Which branches a head-office login may see. Super admin, head-office read-only and
 * head-office finance see every branch; a regional manager sees only the branches
 * assigned to them (none until a super admin assigns some).
 */
@Service
public class HeadOfficeAccess {

    private final HeadOfficeScopeRepository scopes;
    private final AppUserRepository users;
    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    private final TransactionTemplate tx;

    public HeadOfficeAccess(HeadOfficeScopeRepository scopes, AppUserRepository users, SchoolRepository schools,
                            TenantExecutionService tenants, PlatformTransactionManager txManager) {
        this.scopes = scopes;
        this.users = users;
        this.schools = schools;
        this.tenants = tenants;
        this.tx = new TransactionTemplate(txManager);
    }

    private static Optional<AuthenticatedUser> caller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser u ? Optional.of(u) : Optional.empty();
    }

    /** True when the caller is head-office staff below the super admin. */
    public boolean isHeadOfficeStaff() {
        return caller().map(u -> !u.hasRole(UserRole.SUPER_ADMIN)
            && u.getRoles().stream().anyMatch(UserRole.HEAD_OFFICE_STAFF::contains)).orElse(false);
    }

    /**
     * The branches the caller may see: empty means every branch. Only regional managers
     * get a list, and theirs may be empty-but-present (no branches assigned yet).
     */
    public Optional<Set<UUID>> visibleSchools() {
        AuthenticatedUser u = caller().orElse(null);
        if (u == null || u.hasRole(UserRole.SUPER_ADMIN) || u.hasRole(UserRole.HO_READONLY) || u.hasRole(UserRole.HO_FINANCE)) {
            return Optional.empty();
        }
        if (u.hasRole(UserRole.HO_REGIONAL)) {
            return Optional.of(scopeOf(u.getUserId()));
        }
        return Optional.empty();
    }

    public boolean canSee(UUID schoolId) {
        return visibleSchools().map(s -> s.contains(schoolId)).orElse(true);
    }

    public Set<UUID> scopeOf(UUID userId) {
        return tenants.inMaster(() -> scopes.findByUserId(userId).stream()
            .map(HeadOfficeScope::getSchoolId).collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    /** Super admin assigns a regional manager's branches. */
    public Set<UUID> setScope(UUID userId, Collection<UUID> schoolIds) {
        Set<UUID> wanted = new LinkedHashSet<>(schoolIds == null ? List.of() : schoolIds);
        return tenants.inMaster(() -> tx.execute(status -> {
            AppUser user = users.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
            if (!user.getRoles().contains(UserRole.HO_REGIONAL)) {
                throw new BusinessLogicException("Only a regional manager login has assigned branches");
            }
            long known = schools.findAllById(wanted).size();
            if (known != wanted.size()) {
                throw new BusinessLogicException("One of the branches does not exist");
            }
            scopes.deleteByUserId(userId);
            scopes.flush();
            wanted.forEach(id -> scopes.save(new HeadOfficeScope(userId, id)));
            return wanted;
        }));
    }
}
