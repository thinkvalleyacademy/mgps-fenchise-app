package com.mgps.user.service;

import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppUserDetailsServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @Test
    void shouldBuildAuthoritiesFromRolePermissions() {
        RolePermissionService rolePermissionService = new RolePermissionService();
        AppUserDetailsService service = new AppUserDetailsService(appUserRepository, rolePermissionService);

        AppUser user = AppUser.builder()
            .id(UUID.randomUUID())
            .email("admin@example.com")
            .passwordHash("hashed")
            .role(UserRole.SUPER_ADMIN)
            .status(UserStatus.ACTIVE)
            .build();

        when(appUserRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(user));

        UserDetails details = service.loadUserByUsername("admin@example.com");

        assertThat(details.getAuthorities())
            .extracting("authority")
            .contains("ROLE_SUPER_ADMIN", "USER_MANAGE_PERMISSIONS", "USER_LIST", "USER_READ");
    }

    private AppUserDetailsService ownerService(UUID userId, UUID home, java.util.List<UUID> granted) {
        AppUserDetailsService service = new AppUserDetailsService(appUserRepository, new RolePermissionService());
        com.mgps.tenant.TenantExecutionService tenants = org.mockito.Mockito.mock(com.mgps.tenant.TenantExecutionService.class);
        org.mockito.Mockito.lenient().when(tenants.inMaster(org.mockito.ArgumentMatchers.any(java.util.function.Supplier.class)))
            .thenAnswer(inv -> ((java.util.function.Supplier<?>) inv.getArgument(0)).get());
        com.mgps.branchaccess.BranchGrantRepository grants = org.mockito.Mockito.mock(com.mgps.branchaccess.BranchGrantRepository.class);
        org.mockito.Mockito.lenient().when(grants.findByUserId(userId)).thenReturn(granted.stream().map(id -> {
            com.mgps.branchaccess.BranchGrant g = new com.mgps.branchaccess.BranchGrant();
            g.userId = userId; g.schoolId = id; return g;
        }).toList());
        service.setBranchAccess(tenants, grants);
        AppUser owner = AppUser.builder().id(userId).schoolId(home).email("owner@example.com").passwordHash("h")
            .role(UserRole.SCHOOL_ADMIN).status(UserStatus.ACTIVE).build();
        when(appUserRepository.findByEmail("owner@example.com")).thenReturn(Optional.of(owner));
        return service;
    }

    @Test
    void tokenForAGrantedBranchUsesThatBranch() {
        UUID id = UUID.randomUUID(), home = UUID.randomUUID(), other = UUID.randomUUID();
        UserDetails d = ownerService(id, home, java.util.List.of(other)).loadForToken("owner@example.com", other.toString());
        assertThat(((com.mgps.user.security.AuthenticatedUser) d).getSchoolId()).isEqualTo(other);
        assertThat(((com.mgps.user.security.AuthenticatedUser) d).getUserId()).isEqualTo(id);
    }

    @Test
    void tokenForABranchNoLongerGrantedIsRefused() {
        UUID id = UUID.randomUUID(), home = UUID.randomUUID(), other = UUID.randomUUID();
        assertThat(ownerService(id, home, java.util.List.of()).loadForToken("owner@example.com", other.toString())).isNull();
    }

    @Test
    void tokenForOwnBranchIsUnchanged() {
        UUID id = UUID.randomUUID(), home = UUID.randomUUID();
        UserDetails d = ownerService(id, home, java.util.List.of()).loadForToken("owner@example.com", home.toString());
        assertThat(((com.mgps.user.security.AuthenticatedUser) d).getSchoolId()).isEqualTo(home);
    }
}
