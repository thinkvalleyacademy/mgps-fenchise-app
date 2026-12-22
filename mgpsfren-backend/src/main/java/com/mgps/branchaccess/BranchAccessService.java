package com.mgps.branchaccess;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.dto.UserDtos.AuthResponse;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.service.UserService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Owners who run more than one branch (#63). Head office lets a branch admin or principal also run other branches;
 * each such branch gets its own copy of the account (same id and email, no password of its own: sign-in is always
 * through head office's record). The person switches between their branches without signing in again.
 */
@Service
public class BranchAccessService {
    /** Never matches any password: the branch copy can't be signed in to directly. */
    static final String NO_PASSWORD = "!branch-access";

    private final BranchGrantRepository grants;
    private final AppUserRepository users;
    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    private final UserService userService;
    private final ActivityLogService activityLog;

    public BranchAccessService(BranchGrantRepository grants, AppUserRepository users, SchoolRepository schools,
                               TenantExecutionService tenants, UserService userService, ActivityLogService activityLog) {
        this.grants = grants;
        this.users = users;
        this.schools = schools;
        this.tenants = tenants;
        this.userService = userService;
        this.activityLog = activityLog;
    }

    static AuthenticatedUser caller() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser u)) throw new AccessDeniedException("Sign in first");
        return u;
    }

    static boolean runsABranch(AppUser u) {
        return u.getSchoolId() != null && (u.getRole() == UserRole.SCHOOL_ADMIN || u.getRole() == UserRole.PRINCIPAL);
    }

    private Optional<AppUser> masterUser(UUID id) { return tenants.inMaster(() -> users.findById(id)); }

    /** The person's own branch first, then the others they run, by name. */
    List<UUID> branchIds(AppUser master) {
        List<UUID> out = new ArrayList<>();
        out.add(master.getSchoolId());
        tenants.inMaster(() -> grants.findByUserId(master.getId())).stream()
            .map(g -> g.schoolId).filter(id -> !id.equals(master.getSchoolId())).forEach(out::add);
        return out;
    }

    /** The branches the caller can switch to. One entry (their own) for everyone who runs a single branch. */
    public List<Map<String, Object>> myBranches() {
        AuthenticatedUser me = caller();
        AppUser master = masterUser(me.getUserId()).orElse(null);
        UUID current = me.getSchoolId();
        if (master == null || !runsABranch(master)) {
            return current == null ? List.of() : tenants.inMaster(() -> schools.findById(current)).map(s -> List.of(row(s, true, true))).orElse(List.of());
        }
        Map<UUID, School> byId = new HashMap<>();
        List<UUID> ids = branchIds(master);
        tenants.inMaster(() -> schools.findAllById(ids)).forEach(s -> byId.put(s.getId(), s));
        List<Map<String, Object>> out = new ArrayList<>();
        for (UUID id : ids) {
            School s = byId.get(id);
            if (s != null) out.add(row(s, id.equals(master.getSchoolId()), id.equals(current)));
        }
        out.subList(1, out.size()).sort(Comparator.comparing(m -> String.valueOf(m.get("name")), String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static Map<String, Object> row(School s, boolean home, boolean current) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schoolId", s.getId());
        m.put("name", s.getName());
        m.put("city", s.getCity());
        m.put("open", s.getStatus() == SchoolStatus.ACTIVE);
        m.put("home", home);
        m.put("current", current);
        return m;
    }

    /** The branches the caller runs, for roll-up reports; just their own when they run one. */
    public Set<UUID> myBranchIds() {
        AuthenticatedUser me = caller();
        AppUser master = masterUser(me.getUserId()).orElse(null);
        if (master == null || !runsABranch(master)) return me.getSchoolId() == null ? Set.of() : Set.of(me.getSchoolId());
        return new LinkedHashSet<>(branchIds(master));
    }

    public AuthResponse switchTo(UUID schoolId) {
        AuthenticatedUser me = caller();
        AppUser master = masterUser(me.getUserId()).filter(BranchAccessService::runsABranch)
            .orElseThrow(() -> new AccessDeniedException("Only branch admins and principals switch branches"));
        if (!branchIds(master).contains(schoolId)) throw new AccessDeniedException("You don't have access to that branch");
        School school = tenants.inMaster(() -> schools.findById(schoolId)).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
        AuthResponse session = userService.sessionAt(school, master.getId());
        tenants.inTenant(school, () -> activityLog.record(schoolId, master.getId(), master.getEmail(), "BRANCH_SWITCHED_IN", "USER", master.getId(),
            Map.of("from", String.valueOf(me.getSchoolId()))));
        return session;
    }

    // ---------------------------------------------------------------- head office

    public Map<String, Object> grantsOf(UUID userId) {
        AppUser master = masterUser(userId).filter(BranchAccessService::runsABranch)
            .orElseThrow(() -> new ResourceNotFoundException("Not a branch admin or principal"));
        List<UUID> extra = branchIds(master).subList(1, branchIds(master).size());
        return Map.of("userId", userId, "home", master.getSchoolId(), "schoolIds", extra);
    }

    /** Sets exactly which other branches the person runs. New ones get an account copy; dropped ones are switched off. */
    public Map<String, Object> setGrants(UUID userId, Collection<UUID> wanted) {
        AuthenticatedUser me = caller();
        if (!me.hasRole(UserRole.SUPER_ADMIN)) throw new AccessDeniedException("Only the super admin gives access to more branches");
        AppUser master = masterUser(userId).filter(BranchAccessService::runsABranch)
            .orElseThrow(() -> new ResourceNotFoundException("Not a branch admin or principal"));
        if (master.getStatus() != UserStatus.ACTIVE) throw new BusinessLogicException("This login is switched off");
        Set<UUID> want = new LinkedHashSet<>(wanted == null ? List.of() : wanted);
        want.remove(master.getSchoolId());
        Map<UUID, School> byId = new HashMap<>();
        tenants.inMaster(() -> schools.findAll()).forEach(s -> byId.put(s.getId(), s));
        for (UUID id : want) {
            School s = byId.get(id);
            if (s == null) throw new BusinessLogicException("One of the chosen branches doesn't exist");
        }
        List<BranchGrant> have = tenants.inMaster(() -> grants.findByUserId(userId));
        Set<UUID> haveIds = new HashSet<>();
        have.forEach(g -> haveIds.add(g.schoolId));

        for (UUID id : want) {
            if (haveIds.contains(id)) continue;
            School s = byId.get(id);
            if (s.getStatus() != SchoolStatus.ACTIVE) throw new BusinessLogicException(s.getName() + " is suspended or closed");
            tenants.inTenant(s, () -> provision(master, s));
            BranchGrant g = new BranchGrant();
            g.id = UUID.randomUUID();
            g.userId = userId;
            g.schoolId = id;
            g.grantedBy = me.getUserId();
            g.grantedAt = LocalDateTime.now();
            tenants.inMaster(() -> grants.save(g));
            log(id, me, "BRANCH_ACCESS_GRANTED", master, s);
        }
        for (BranchGrant g : have) {
            if (want.contains(g.schoolId)) continue;
            School s = byId.get(g.schoolId);
            if (s != null) {
                try {
                    tenants.inTenant(s, () -> users.findById(userId).ifPresent(u -> { u.setStatus(UserStatus.INACTIVE); users.save(u); }));
                } catch (RuntimeException ignored) { }
                log(g.schoolId, me, "BRANCH_ACCESS_REMOVED", master, s);
            }
            tenants.inMaster(() -> grants.deleteById(g.id));
        }
        return grantsOf(userId);
    }

    private void provision(AppUser master, School s) {
        Optional<AppUser> same = users.findById(master.getId());
        if (same.isPresent()) {
            AppUser u = same.get();
            u.setStatus(UserStatus.ACTIVE);
            users.save(u);
            return;
        }
        users.findByEmail(master.getEmail()).ifPresent(other -> {
            throw new BusinessLogicException(master.getEmail() + " already has a different login at " + s.getName() + ". Remove it there first.");
        });
        AppUser copy = AppUser.builder()
            .id(master.getId())
            .schoolId(s.getId())
            .firstName(master.getFirstName())
            .lastName(master.getLastName())
            .email(master.getEmail())
            .phone(master.getPhone())
            .passwordHash(NO_PASSWORD)
            .role(master.getRole())
            .status(UserStatus.ACTIVE)
            .build();
        users.save(copy);
    }

    private void log(UUID schoolId, AuthenticatedUser me, String action, AppUser who, School s) {
        Map<String, Object> d = Map.of("user", who.getEmail(), "branch", s.getName());
        try { tenants.inMaster(() -> activityLog.record(schoolId, me.getUserId(), me.getUsername(), action, "USER", who.getId(), d)); } catch (RuntimeException ignored) { }
        try { tenants.inTenant(s, () -> activityLog.record(schoolId, me.getUserId(), me.getUsername(), action, "USER", who.getId(), d)); } catch (RuntimeException ignored) { }
    }
}
