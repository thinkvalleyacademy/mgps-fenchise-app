package com.mgps.user.service;

import com.mgps.user.entity.AppUser;
import com.mgps.user.service.RolePermissionService;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AppUserDetailsService implements UserDetailsService {

    private final AppUserRepository appUserRepository;
    private final RolePermissionService rolePermissionService;

    public AppUserDetailsService(AppUserRepository appUserRepository, RolePermissionService rolePermissionService) {
        this.appUserRepository = appUserRepository;
        this.rolePermissionService = rolePermissionService;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AppUser user = appUserRepository.findByEmail(username)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        return new AuthenticatedUser(user, buildAuthorities(user));
    }

    private com.mgps.tenant.TenantExecutionService tenants;
    private com.mgps.branchaccess.BranchGrantRepository branchGrants;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setBranchAccess(@org.springframework.context.annotation.Lazy com.mgps.tenant.TenantExecutionService tenants,
                                @org.springframework.context.annotation.Lazy com.mgps.branchaccess.BranchGrantRepository branchGrants) {
        this.tenants = tenants;
        this.branchGrants = branchGrants;
    }

    /**
     * The identity for a token. A token for another branch the person runs (#63) names that branch; where the account
     * is read from head office's records (whose branch is their own), the branch comes from the token, but only while
     * head office still lets them run it. Returns null when the token's branch is no longer theirs.
     */
    public UserDetails loadForToken(String email, String tokenSchoolId) {
        AppUser user = appUserRepository.findByEmail(email)
            .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        if (tokenSchoolId == null || user.getSchoolId() == null || tokenSchoolId.equals(user.getSchoolId().toString())) {
            return new AuthenticatedUser(user, buildAuthorities(user));
        }
        java.util.UUID school = java.util.UUID.fromString(tokenSchoolId);
        boolean runsIt = (user.getRole() == com.mgps.user.entity.UserRole.SCHOOL_ADMIN || user.getRole() == com.mgps.user.entity.UserRole.PRINCIPAL)
            && tenants != null && branchGrants != null
            && tenants.inMaster(() -> branchGrants.findByUserId(user.getId()).stream().anyMatch(g -> g.schoolId.equals(school)));
        if (!runsIt) return null;
        AppUser at = new AppUser();
        at.setId(user.getId());
        at.setSchoolId(school);
        at.setFirstName(user.getFirstName());
        at.setLastName(user.getLastName());
        at.setEmail(user.getEmail());
        at.setPhone(user.getPhone());
        at.setPasswordHash("");
        at.setRole(user.getRole());
        at.setAdditionalRoles(user.getAdditionalRoles());
        at.setStatus(user.getStatus());
        return new AuthenticatedUser(at, buildAuthorities(at));
    }

    /** The signed-in identity for a support view (#40): the super admin, acting as a read-only branch admin. */
    public AuthenticatedUser supportUser(String email, java.util.UUID actorId, java.util.UUID schoolId) {
        AppUser u = new AppUser();
        u.setId(actorId);
        u.setSchoolId(schoolId);
        u.setEmail(email);
        u.setFirstName("Head office");
        u.setLastName("(support view)");
        u.setPasswordHash("");
        u.setRole(com.mgps.user.entity.UserRole.SCHOOL_ADMIN);
        u.setStatus(com.mgps.user.entity.UserStatus.ACTIVE);
        return new AuthenticatedUser(u, buildAuthorities(u));
    }

    private List<SimpleGrantedAuthority> buildAuthorities(AppUser user) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>(
            rolePermissionService.getAuthorityNamesForRoles(user.getRoles()));
        user.getRoles().forEach(r -> names.add("ROLE_" + r.name()));
        return names.stream().map(SimpleGrantedAuthority::new).toList();
    }
}
