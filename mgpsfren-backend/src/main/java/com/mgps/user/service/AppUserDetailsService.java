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
