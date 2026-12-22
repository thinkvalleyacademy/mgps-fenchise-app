package com.mgps.branchaccess;

import com.mgps.access.SecurityTestSupport;
import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BranchAccessServiceTest {
    private final BranchGrantRepository grants = mock(BranchGrantRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final SchoolRepository schools = mock(SchoolRepository.class);
    private final TenantExecutionService tenants = mock(TenantExecutionService.class);
    private final UserService userService = mock(UserService.class);
    private final BranchAccessService service = new BranchAccessService(grants, users, schools, tenants, userService, mock(ActivityLogService.class));

    private final UUID home = UUID.randomUUID(), other = UUID.randomUUID(), third = UUID.randomUUID();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(tenants.inMaster(any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
        doAnswer(inv -> { ((Runnable) inv.getArgument(0)).run(); return null; }).when(tenants).inMaster(any(Runnable.class));
        when(tenants.inTenant(any(School.class), any(Supplier.class))).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(1)).get());
        doAnswer(inv -> { ((Runnable) inv.getArgument(1)).run(); return null; }).when(tenants).inTenant(any(School.class), any(Runnable.class));
    }

    @AfterEach
    void tearDown() { SecurityTestSupport.logout(); }

    private AppUser admin(AppUser me) {
        when(users.findById(me.getId())).thenReturn(Optional.of(me));
        return me;
    }

    private BranchGrant grant(UUID user, UUID school) {
        BranchGrant g = new BranchGrant();
        g.id = UUID.randomUUID(); g.userId = user; g.schoolId = school;
        return g;
    }

    private School school(UUID id, SchoolStatus status) {
        School s = new School();
        s.setId(id);
        s.setName("Branch " + id.toString().substring(0, 4));
        s.setStatus(status);
        return s;
    }

    @Test
    void cannotSwitchToABranchNotGranted() {
        AppUser me = admin(SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, home));
        when(grants.findByUserId(me.getId())).thenReturn(List.of(grant(me.getId(), other)));
        assertThrows(AccessDeniedException.class, () -> service.switchTo(third));
        verifyNoInteractions(userService);
    }

    @Test
    void switchesToAGrantedBranch() {
        AppUser me = admin(SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, home));
        when(grants.findByUserId(me.getId())).thenReturn(List.of(grant(me.getId(), other)));
        School s = school(other, SchoolStatus.ACTIVE);
        when(schools.findById(other)).thenReturn(Optional.of(s));
        service.switchTo(other);
        verify(userService).sessionAt(s, me.getId());
    }

    @Test
    void teachersDoNotSwitch() {
        AppUser me = admin(SecurityTestSupport.loginAs(UserRole.TEACHER, home));
        assertThrows(AccessDeniedException.class, () -> service.switchTo(home));
        assertEquals(Set.of(home), service.myBranchIds());
    }

    @Test
    void onlyTheSuperAdminGrants() {
        SecurityTestSupport.loginAs(UserRole.SCHOOL_ADMIN, home);
        assertThrows(AccessDeniedException.class, () -> service.setGrants(UUID.randomUUID(), List.of(other)));
    }

    @Test
    void grantCopiesTheAccountWithoutAPassword() {
        SecurityTestSupport.loginAs(UserRole.SUPER_ADMIN, null);
        AppUser owner = new AppUser();
        owner.setId(UUID.randomUUID()); owner.setSchoolId(home); owner.setRole(UserRole.SCHOOL_ADMIN);
        owner.setEmail("owner@school.test"); owner.setPasswordHash("real-hash"); owner.setStatus(UserStatus.ACTIVE);
        owner.setFirstName("O"); owner.setLastName("W");
        when(users.findById(owner.getId())).thenReturn(Optional.of(owner), Optional.empty(), Optional.of(owner));
        when(users.findByEmail(owner.getEmail())).thenReturn(Optional.empty());
        when(schools.findAll()).thenReturn(List.of(school(home, SchoolStatus.ACTIVE), school(other, SchoolStatus.ACTIVE)));
        when(grants.findByUserId(owner.getId())).thenReturn(List.of());

        service.setGrants(owner.getId(), List.of(other, home));

        verify(users).save(argThat(u -> u.getId().equals(owner.getId()) && other.equals(u.getSchoolId())
            && BranchAccessService.NO_PASSWORD.equals(u.getPasswordHash()) && u.getRole() == UserRole.SCHOOL_ADMIN));
        verify(grants).save(argThat(g -> g.schoolId.equals(other)));
        verify(grants, never()).save(argThat(g -> g.schoolId.equals(home)));
    }

    @Test
    void refusesASuspendedBranch() {
        SecurityTestSupport.loginAs(UserRole.SUPER_ADMIN, null);
        AppUser owner = new AppUser();
        owner.setId(UUID.randomUUID()); owner.setSchoolId(home); owner.setRole(UserRole.PRINCIPAL); owner.setStatus(UserStatus.ACTIVE);
        when(users.findById(owner.getId())).thenReturn(Optional.of(owner));
        when(schools.findAll()).thenReturn(List.of(school(other, SchoolStatus.SUSPENDED)));
        when(grants.findByUserId(owner.getId())).thenReturn(List.of());
        assertThrows(BusinessLogicException.class, () -> service.setGrants(owner.getId(), List.of(other)));
    }
}
