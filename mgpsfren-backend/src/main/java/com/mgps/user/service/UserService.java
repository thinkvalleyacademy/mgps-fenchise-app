package com.mgps.user.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.DuplicateResourceException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.common.util.PiiMasking;
import com.mgps.audit.ActivityLogService;
import com.mgps.school.entity.School;
import com.mgps.tenant.TenantContext;
import com.mgps.user.dto.UserDtos.AuthResponse;
import com.mgps.user.dto.UserDtos.BulkImportResult;
import com.mgps.user.dto.UserDtos.LoginRequest;
import com.mgps.user.dto.UserDtos.LogoutRequest;
import com.mgps.user.dto.UserDtos.RegisterUserRequest;
import com.mgps.user.dto.UserDtos.RefreshRequest;
import com.mgps.user.dto.UserDtos.RowResult;
import com.mgps.user.dto.UserDtos.UserProfile;
import com.mgps.user.dto.UserDtos.UserStatusRequest;
import com.mgps.user.dto.UserDtos.UserUpdateRequest;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import com.mgps.tenant.TenantNamingUtil;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenRevocationService tokenRevocationService;
    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenantExecutionService;
    private final ActivityLogService activityLogService;
    private final TenantGuard tenantGuard;

    public UserService() {
        this(null, null, null, null, null, null, null, null);
    }

    public UserService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       TokenRevocationService tokenRevocationService) {
        this(appUserRepository, passwordEncoder, jwtService, tokenRevocationService, null, null, null, null);
    }

    // Kept for tests constructed before TenantGuard existed; delegates with a
    // default (non-null) guard rather than silently disabling cross-tenant checks.
    public UserService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       TokenRevocationService tokenRevocationService, SchoolRepository schoolRepository,
                       TenantExecutionService tenantExecutionService,
                       ActivityLogService activityLogService) {
        this(appUserRepository, passwordEncoder, jwtService, tokenRevocationService, schoolRepository,
            tenantExecutionService, activityLogService, null);
    }

    @Autowired
    public UserService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       TokenRevocationService tokenRevocationService, SchoolRepository schoolRepository,
                       TenantExecutionService tenantExecutionService,
                       ActivityLogService activityLogService,
                       TenantGuard tenantGuard) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.tokenRevocationService = tokenRevocationService;
        this.schoolRepository = schoolRepository;
        this.tenantExecutionService = tenantExecutionService;
        this.activityLogService = activityLogService;
        // TenantGuard is stateless; never leave it null or the cross-tenant checks
        // below would silently become no-ops.
        this.tenantGuard = tenantGuard != null ? tenantGuard : new TenantGuard();
    }

    public AuthResponse registerUser(RegisterUserRequest request) {
        AppUser saved;
        // No password typed in: the account gets an unguessable one and the admin
        // sends the user a one-time set-password link instead.
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            request.setPassword(randomPassword());
        }
        log.info("registerUser request | schoolId={} email={} role={} passwordLength={}",
            request.getSchoolId(), PiiMasking.maskEmail(request.getEmail()), request.getRole(),
            request.getPassword() == null ? 0 : request.getPassword().length());
        if (request.getAdditionalRoles() != null && request.getAdditionalRoles().stream().anyMatch(UserRole::isHeadOffice)) {
            throw new BusinessLogicException("Head-office roles cannot be additional roles");
        }
        if (request.getRole() != null && request.getRole().isHeadOffice() && request.getSchoolId() != null) {
            throw new BusinessLogicException("Head-office logins do not belong to a school");
        }
        assertCallerMayAssign(request.getSchoolId(), request.getRole(), request.getAdditionalRoles());
        if (request.getSchoolId() == null) {
            saved = createUser(request);
        } else {
            // Without this, any principal holding USER_CREATE could provision a
            // user (of any role) inside another school's database.
            tenantGuard.assertSchoolAccessible(request.getSchoolId());
            saved = createUserInTenant(request);
        }

        return buildAuthResponse(saved);
    }

    private AppUser createUserInTenant(RegisterUserRequest request) {
        School school = tenantExecutionService.inMaster(() -> schoolRepository.findByIdWithSubscriptionPlan(request.getSchoolId()))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));

        String email = normalizeEmail(request.getEmail());
        UUID userId = UUID.randomUUID();
        String passwordHash = passwordEncoder.encode(request.getPassword());

        log.info("createUserInTenant start | schoolId={} schoolName={} database={} email={} currentTenant={}",
            school.getId(), school.getName(), school.getDatabaseName(), PiiMasking.maskEmail(email), TenantContext.getTenant());

        AppUser savedMaster = null;
        AppUser savedTenant = null;

        // Duplicate checks must happen before any save to avoid partial insertions.
        boolean masterExists = tenantExecutionService.inMaster(() -> {
            log.info("createUserInTenant master-duplicate-check | email={} currentTenant={}", PiiMasking.maskEmail(email), TenantContext.getTenant());
            var existing = appUserRepository.findByEmail(email);
            log.info("createUserInTenant master-duplicate-check result | email={} found={}", PiiMasking.maskEmail(email), existing.isPresent());
            return existing.isPresent();
        });
        if (masterExists) {
            throw new DuplicateResourceException("User already exists with email: " + email);
        }

        boolean tenantExists = tenantExecutionService.inTenant(school, () -> {
            log.info("createUserInTenant tenant-duplicate-check | email={} currentTenant={}", PiiMasking.maskEmail(email), TenantContext.getTenant());
            var existing = appUserRepository.findByEmail(email);
            log.info("createUserInTenant tenant-duplicate-check result | email={} found={}", PiiMasking.maskEmail(email), existing.isPresent());
            return existing.isPresent();
        });
        if (tenantExists) {
            throw new DuplicateResourceException("User already exists with email: " + email);
        }

        try {
            savedMaster = tenantExecutionService.inMaster(() -> {
                AppUser masterUser = buildUser(request, userId, email, passwordHash);
                AppUser saved = appUserRepository.save(masterUser);
                log.info("createUserInTenant master-saved | userId={} email={} schoolId={}",
                    saved.getId(), PiiMasking.maskEmail(saved.getEmail()), saved.getSchoolId());
                return saved;
            });

            savedTenant = tenantExecutionService.inTenant(school, () -> {
                AppUser tenantUser = buildUser(request, userId, email, passwordHash);
                log.info("createUserInTenant tenant-save-target | email={} expectedDatabase={}",
                    PiiMasking.maskEmail(email), school.getDatabaseName());
                AppUser saved = appUserRepository.save(tenantUser);
                log.info("createUserInTenant tenant-saved | userId={} email={} schoolId={} expectedDatabase={}",
                    saved.getId(), PiiMasking.maskEmail(saved.getEmail()), saved.getSchoolId(), school.getDatabaseName());
                return saved;
            });

            recordUserCreated(school, savedMaster, savedTenant);
            return savedTenant;
        } catch (RuntimeException ex) {
            if (savedTenant != null) {
                AppUser tenantUserToDelete = savedTenant;
                try {
                    tenantExecutionService.inTenant(school, () -> appUserRepository.deleteById(tenantUserToDelete.getId()));
                } catch (Exception cleanupEx) {
                    log.warn("Failed to rollback tenant user {} after registration failure", tenantUserToDelete.getId(), cleanupEx);
                }
            }
            if (savedMaster != null) {
                AppUser masterUserToDelete = savedMaster;
                try {
                    tenantExecutionService.inMaster(() -> appUserRepository.deleteById(masterUserToDelete.getId()));
                } catch (Exception cleanupEx) {
                    log.warn("Failed to rollback master user {} after registration failure", masterUserToDelete.getId(), cleanupEx);
                }
            }
            throw ex;
        }
    }

    private AppUser createUser(RegisterUserRequest request) {
        if (tenantExecutionService != null) {
            return tenantExecutionService.inMaster(() -> createUserInCurrentDataSource(request));
        }
        return createUserInCurrentDataSource(request);
    }

    private AppUser createUserInCurrentDataSource(RegisterUserRequest request) {
        String email = normalizeEmail(request.getEmail());
        if (appUserRepository.existsByEmail(email)) {
            throw new DuplicateResourceException("User already exists with email: " + email);
        }

        AppUser user = buildUser(
            request, UUID.randomUUID(), email, passwordEncoder.encode(request.getPassword()));
        return appUserRepository.save(user);
    }

    private AppUser buildUser(RegisterUserRequest request, UUID userId, String email, String passwordHash) {
        AppUser user = AppUser.builder()
            .id(userId)
            .schoolId(request.getSchoolId())
            .firstName(request.getFirstName())
            .lastName(request.getLastName())
            .email(email)
            .phone(request.getPhone())
            .passwordHash(passwordHash)
            .role(request.getRole())
            .status(UserStatus.ACTIVE)
            .build();
        user.setAdditionalRoles(request.getAdditionalRoles());
        return user;
    }

    public AuthResponse login(LoginRequest request) {
        if (isPartnerLogin(request)) {
            School school = resolveSchool(request.getSchoolCode());
            return tenantExecutionService.inTenant(school, () -> loginAgainstCurrentDataSource(request));
        }
        return tenantExecutionService.inMaster(() -> loginAgainstCurrentDataSource(request));
    }

    private AuthResponse loginAgainstCurrentDataSource(LoginRequest request) {
        String email = normalizeEmail(request.getEmail());
        AppUser user = appUserRepository.findByEmail(email).orElse(null);
        if (user == null) {
            auditSignIn(null, email, false, "unknown email");
            throw new ResourceNotFoundException("Invalid email or password");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            auditSignIn(user, email, false, "login not active");
            throw new ResourceNotFoundException("User account is not active");
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            auditSignIn(user, email, false, "wrong password");
            throw new ResourceNotFoundException("Invalid email or password");
        }
        assertBranchOpen(user);

        if (twoFactorService != null && twoFactorService.isEnabled(user.getId())) {
            // Password right; the authenticator code still has to be shown before any token is issued.
            UUID schoolForLogin = isPartnerLogin(request) ? resolveSchool(request.getSchoolCode()).getId() : null;
            AuthResponse challenge = new AuthResponse();
            challenge.setTwoFactorRequired(true);
            challenge.setChallengeToken(twoFactorService.createChallenge(user.getId(), schoolForLogin));
            challenge.setTokenType(null);
            return challenge;
        }

        user.setLastLoginAt(LocalDateTime.now());
        appUserRepository.save(user);
        copySignInStamp(user);
        auditSignIn(user, email, true, null);
        return buildAuthResponse(user);
    }

    /**
     * A school user exists in master and in the school's own database with the same id; sign-in
     * writes only the copy it ran against. Once that commits, copy the time to the other, so the
     * school's user list (read from its own database) shows who has really signed in.
     */
    private void copySignInStamp(AppUser user) {
        UUID schoolId = user.getSchoolId();
        LocalDateTime at = user.getLastLoginAt();
        UUID userId = user.getId();
        if (schoolId == null || at == null) {
            return;
        }
        Runnable copy = () -> {
            try {
                tenantExecutionService.inMaster(() -> stampIfOlder(userId, at));
                tenantExecutionService.inMaster(() -> schoolRepository.findById(schoolId))
                    .ifPresent(school -> tenantExecutionService.inTenant(school, () -> stampIfOlder(userId, at)));
            } catch (RuntimeException e) {
                log.warn("Could not copy sign-in time for user {}: {}", userId, e.getMessage());
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { copy.run(); }
                });
        } else {
            copy.run();
        }
    }

    private void stampIfOlder(UUID userId, LocalDateTime at) {
        appUserRepository.findById(userId).ifPresent(u -> {
            if (u.getLastLoginAt() == null || u.getLastLoginAt().isBefore(at)) {
                u.setLastLoginAt(at);
                appUserRepository.save(u);
            }
        });
    }

    /** Second step of a two-step sign-in: the challenge from the password step plus a code. */
    public AuthResponse completeTwoFactorLogin(String challengeToken, String code) {
        if (twoFactorService == null) {
            throw new BusinessLogicException("Two-step sign-in is not available");
        }
        com.mgps.user.twofactor.TwoFactorService.Challenge c = twoFactorService.completeChallenge(challengeToken, code);
        java.util.function.Supplier<AuthResponse> finish = () -> {
            AppUser user = appUserRepository.findById(c.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Invalid email or password"));
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new ResourceNotFoundException("User account is not active");
            }
            assertBranchOpen(user);
            user.setLastLoginAt(LocalDateTime.now());
            appUserRepository.save(user);
            copySignInStamp(user);
            auditSignIn(user, user.getEmail(), true, "two-step");
            return buildAuthResponse(user);
        };
        if (c.schoolId() != null) {
            School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(c.schoolId()))
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));
            return tenantExecutionService.inTenant(school, finish);
        }
        return tenantExecutionService.inMaster(finish);
    }

    private com.mgps.user.twofactor.TwoFactorService twoFactorService;

    private com.mgps.school.service.SchoolAccessGate accessGate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAccessGate(com.mgps.school.service.SchoolAccessGate accessGate) {
        this.accessGate = accessGate;
    }

    /** A suspended or inactive branch's staff and parents cannot sign in (#43); head office is unaffected. */
    private void assertBranchOpen(AppUser user) {
        if (accessGate != null && user.getSchoolId() != null) accessGate.assertOpen(user.getSchoolId());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTwoFactorService(com.mgps.user.twofactor.TwoFactorService twoFactorService) {
        this.twoFactorService = twoFactorService;
    }

    private boolean isPartnerLogin(LoginRequest request) {
        return request.getSchoolCode() != null
            && !request.getSchoolCode().isBlank()
            && !TenantNamingUtil.CLIENT_TENANT_ID.equalsIgnoreCase(request.getSchoolCode().trim());
    }

    private School resolveSchool(String schoolCode) {
        String normalizedCode = schoolCode.trim();
        return tenantExecutionService.inMaster(() -> {
            try {
                return schoolRepository.findById(UUID.fromString(normalizedCode));
            } catch (IllegalArgumentException ignored) {
                return schoolRepository.findByDatabaseNameIgnoreCase(normalizedCode)
                    .or(() -> schoolRepository.findByCodeIgnoreCase(normalizedCode))
                    .or(() -> schoolRepository.findAll().stream()
                        .filter(school -> TenantNamingUtil.generateTenantId(
                            school.getName(), school.getCity(), school.getPostalCode())
                            .equalsIgnoreCase(normalizedCode))
                        .findFirst());
            }
        }).orElseThrow(() -> new ResourceNotFoundException("School code not found"));
    }

    public AuthResponse refreshToken(RefreshRequest request) {
        if (request == null || request.getRefreshToken() == null || request.getRefreshToken().isBlank()) {
            throw new ResourceNotFoundException("Refresh token is required");
        }

        String refreshToken = request.getRefreshToken().trim();
        if (!jwtService.isTokenValid(refreshToken) || !"refresh".equals(jwtService.extractTokenType(refreshToken))) {
            throw new ResourceNotFoundException("Invalid refresh token");
        }

        String tokenId = jwtService.extractTokenId(refreshToken);
        if (tokenRevocationService.isRevoked(tokenId)) {
            throw new ResourceNotFoundException("Refresh token has been revoked");
        }

        String email = jwtService.extractEmail(refreshToken);
        String tenantId = jwtService.extractTenantId(refreshToken);

        // The refresh token itself names the tenant it was issued for. Resolving
        // the user against the ambient request context instead would let a token
        // from school A be exchanged for a session in school B whenever the same
        // email exists in both databases.
        if (tenantId == null || tenantId.isBlank()) {
            return tenantExecutionService.inMaster(() -> buildAuthResponse(loadUserByEmail(email)));
        }

        School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(UUID.fromString(tenantId)))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        if (accessGate != null) accessGate.assertOpen(school.getId());
        return tenantExecutionService.inTenant(school, () -> buildAuthResponse(loadUserByEmail(email)));
    }

    private AppUser loadUserByEmail(String email) {
        return appUserRepository.findByEmail(email)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    public void logout(LogoutRequest request) {
        if (request == null) {
            return;
        }

        revokeTokenIfPresent(request.getAccessToken());
        revokeTokenIfPresent(request.getRefreshToken());
    }

    public boolean hasSuperAdmin() {
        if (tenantExecutionService != null) {
            return tenantExecutionService.inMaster(() -> appUserRepository.existsByRole(UserRole.SUPER_ADMIN));
        }
        return appUserRepository.existsByRole(UserRole.SUPER_ADMIN);
    }

    public UserProfile getCurrentProfile() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return toProfile(appUserRepository.findByEmail(email)
            .orElseThrow(() -> new ResourceNotFoundException("User not found")));
    }

    public UserProfile getUserProfile(UUID userId) {
        return toProfile(appUserRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found")));
    }

    public Page<UserProfile> getAllUsers(Pageable pageable) {
        return appUserRepository.findAll(pageable).map(this::toProfile);
    }

    public Page<UserProfile> getUsersBySchool(UUID schoolId, Pageable pageable) {
        tenantGuard.assertSchoolAccessible(schoolId);
        School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(schoolId))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        return tenantExecutionService.inTenant(
            school, () -> appUserRepository.findBySchoolId(schoolId, pageable).map(this::toProfile));
    }

    private void recordUserCreated(School school, AppUser masterUser, AppUser tenantUser) {
        String actorEmail = currentActorEmail();
        Map<String, Object> details = Map.of(
            "email", PiiMasking.maskEmail(tenantUser.getEmail()),
            "role", tenantUser.getRole().name(),
            "schoolName", school.getName(),
            "subscription", school.getSubscriptionPlan() != null
                ? school.getSubscriptionPlan().getPlanName()
                : "NONE"
        );
        tenantExecutionService.inMaster(() -> activityLogService.record(
            school.getId(), null, actorEmail, "USER_CREATED", "APP_USER", masterUser.getId(), details));
        tenantExecutionService.inTenant(school, () -> activityLogService.record(
            school.getId(), null, actorEmail, "USER_CREATED", "APP_USER", tenantUser.getId(), details));
    }

    private String currentActorEmail() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null ? authentication.getName() : null;
    }

    private String normalizeEmail(String email) {
        return email.toLowerCase().trim();
    }

    public UserProfile updateStatus(UUID userId, UserStatusRequest request) {
        if (request.getSchoolId() == null) {
            return updateCurrentDataSourceStatus(userId, request);
        }

        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(request.getSchoolId()))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        tenantExecutionService.inMaster(() -> updateCurrentDataSourceStatus(userId, request));
        return tenantExecutionService.inTenant(school, () -> updateCurrentDataSourceStatus(userId, request));
    }

    private UserProfile updateCurrentDataSourceStatus(UUID userId, UserStatusRequest request) {
        AppUser user = appUserRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        UserStatus before = user.getStatus();
        user.setStatus(request.getStatus());
        UserProfile saved = toProfile(appUserRepository.save(user));
        if (before != request.getStatus()) {
            audit(user.getSchoolId(), "USER_STATUS_CHANGED", userId, Map.of(
                "user", PiiMasking.maskEmail(user.getEmail()),
                "before", String.valueOf(before), "after", String.valueOf(request.getStatus())));
        }
        return saved;
    }

    /** Audit in the current database; never lets a failed write undo the change. */
    private void audit(UUID schoolId, String action, UUID entityId, Map<String, ?> details) {
        if (activityLogService != null) {
            activityLogService.recordByCurrentUser(schoolId, action, "APP_USER", entityId, details);
        }
    }

    /** Sign-ins, good and bad, go to the head-office log in their own transaction (a failed one rolls back). */
    private void auditSignIn(AppUser user, String email, boolean ok, String why) {
        if (activityLogService == null) return;
        try {
            Map<String, Object> details = new java.util.LinkedHashMap<>();
            details.put("email", PiiMasking.maskEmail(email));
            if (why != null) details.put("reason", why);
            tenantExecutionService.inMaster(() -> activityLogService.record(user != null ? user.getSchoolId() : null,
                user != null ? user.getId() : null, email, ok ? "SIGNED_IN" : "SIGN_IN_FAILED", "APP_USER",
                user != null ? user.getId() : null, details));
        } catch (RuntimeException e) {
            log.warn("Could not audit sign-in: {}", e.getMessage());
        }
    }

    public UserProfile updateUser(UUID userId, UserUpdateRequest request) {
        if (request.getAdditionalRoles() != null && request.getAdditionalRoles().stream().anyMatch(UserRole::isHeadOffice)) {
            throw new BusinessLogicException("Head-office roles cannot be additional roles");
        }
        if (request.getRole() != null && request.getRole().isHeadOffice() && request.getSchoolId() != null) {
            throw new BusinessLogicException("Head-office roles are for head-office logins, not school logins");
        }
        if (request.getRole() != null && request.getRole().isHeadOffice()) {
            // schoolId is irrelevant here: promoting anyone needs a super admin caller.
            assertCallerMayAssign(UUID.randomUUID(), request.getRole(), request.getAdditionalRoles());
        }
        if (request.getSchoolId() == null) {
            return updateCurrentDataSourceUser(userId, request);
        }

        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(request.getSchoolId()))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        tenantExecutionService.inMaster(() -> updateCurrentDataSourceUser(userId, request));
        return tenantExecutionService.inTenant(school, () -> updateCurrentDataSourceUser(userId, request));
    }

    private UserProfile updateCurrentDataSourceUser(UUID userId, UserUpdateRequest request) {
        AppUser user = appUserRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (request.getFirstName() != null) user.setFirstName(request.getFirstName());
        if (request.getLastName() != null) user.setLastName(request.getLastName());
        if (request.getEmail() != null) user.setEmail(request.getEmail().toLowerCase().trim());
        if (request.getPhone() != null) user.setPhone(request.getPhone());
        String rolesBefore = String.valueOf(user.getRoles());
        if (request.getRole() != null) user.setRole(request.getRole());
        if (request.getAdditionalRoles() != null) user.setAdditionalRoles(request.getAdditionalRoles());
        UserProfile saved = toProfile(appUserRepository.save(user));
        String rolesAfter = String.valueOf(user.getRoles());
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("user", PiiMasking.maskEmail(user.getEmail()));
        if (!rolesBefore.equals(rolesAfter)) { details.put("rolesBefore", rolesBefore); details.put("rolesAfter", rolesAfter); }
        audit(user.getSchoolId(), rolesBefore.equals(rolesAfter) ? "USER_UPDATED" : "USER_ROLES_CHANGED", userId, details);
        return saved;
    }

    public void deleteUser(UUID userId) {
        deleteUser(userId, null);
    }

    public void deleteUser(UUID userId, UUID schoolId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser me
            && userId.equals(me.getUserId())) {
            throw new BusinessLogicException("You can't delete your own account");
        }
        if (schoolId == null) {
            AppUser removed = appUserRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
            deleteCurrentDataSourceUser(userId);
            if (activityLogService != null) {
                activityLogService.recordByCurrentUser(removed.getSchoolId(), "USER_DELETED", "APP_USER", userId, Map.of(
                    "email", PiiMasking.maskEmail(removed.getEmail()), "role", removed.getRole().name()));
            }
            return;
        }

        tenantGuard.assertSchoolAccessible(schoolId);
        School school = tenantExecutionService.inMaster(() -> schoolRepository.findById(schoolId))
            .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        AppUser removed = tenantExecutionService.inTenant(school, () -> appUserRepository.findById(userId))
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        tenantExecutionService.inTenant(school, () -> deleteCurrentDataSourceUser(userId));
        tenantExecutionService.inMaster(() -> deleteCurrentDataSourceUser(userId));
        if (activityLogService != null) {
            Map<String, Object> details = Map.of(
                "email", PiiMasking.maskEmail(removed.getEmail()),
                "role", removed.getRole().name());
            tenantExecutionService.inMaster(() -> activityLogService.recordByCurrentUser(
                schoolId, "USER_DELETED", "APP_USER", userId, details));
            tenantExecutionService.inTenant(school, () -> activityLogService.recordByCurrentUser(
                schoolId, "USER_DELETED", "APP_USER", userId, details));
        }
    }

    private void deleteCurrentDataSourceUser(UUID userId) {
        AppUser user = appUserRepository.findById(userId)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        appUserRepository.deleteById(userId);
    }

    public BulkImportResult bulkImportUsers(MultipartFile file, UUID defaultSchoolId) {
        if (file == null || file.isEmpty()) {
            throw new ResourceNotFoundException("CSV file is required");
        }

        List<RowResult> rowResults = new ArrayList<>();
        int createdCount = 0;
        int totalRows = 0;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                throw new ResourceNotFoundException("CSV file is empty");
            }

            String line;
            int rowNumber = 1;
            while ((line = reader.readLine()) != null) {
                rowNumber++;
                if (line.isBlank()) {
                    continue;
                }

                totalRows++;
                RowResult rowResult = processCsvRow(line, rowNumber, defaultSchoolId);
                rowResults.add(rowResult);
                if (rowResult.isSuccess()) {
                    createdCount++;
                }
            }
        } catch (IOException ex) {
            throw new ResourceNotFoundException("Failed to read CSV file");
        }

        BulkImportResult result = new BulkImportResult();
        result.setTotalRows(totalRows);
        result.setCreatedCount(createdCount);
        result.setFailedCount(totalRows - createdCount);
        result.setRowResults(rowResults);
        return result;
    }

    /**
     * A fresh session for this user in another branch they run (#63): the branch's own copy of the account, so the
     * tokens name that branch and refreshing them stays there.
     */
    public AuthResponse sessionAt(School school, UUID userId) {
        if (accessGate != null) accessGate.assertOpen(school.getId());
        return tenantExecutionService.inTenant(school, () -> {
            AppUser user = appUserRepository.findById(userId)
                .filter(u -> u.getStatus() == UserStatus.ACTIVE && school.getId().equals(u.getSchoolId()))
                .orElseThrow(() -> new ResourceNotFoundException("You don't have access to that branch"));
            return buildAuthResponse(user);
        });
    }

    private AuthResponse buildAuthResponse(AppUser user) {
        String tenantId = resolveTenantId(user);
        AuthResponse response = new AuthResponse();
        response.setAccessToken(jwtService.generateAccessToken(user, tenantId));
        response.setRefreshToken(jwtService.generateRefreshToken(user, tenantId));
        response.setExpiresIn(jwtService.getExpirationMs());
        response.setProfile(toProfile(user));
        return response;
    }

    private String resolveTenantId(AppUser user) {
        if (user == null) {
            return null;
        }

        if (user.getRole() != null && user.getRole().isHeadOffice()) {
            return null;
        }

        if (user.getSchoolId() == null) {
            return null;
        }

        return user.getSchoolId().toString();
    }

    private void revokeTokenIfPresent(String token) {
        if (token == null || token.isBlank()) {
            return;
        }

        String tokenId = jwtService.extractTokenId(token.trim());
        if (tokenId != null) {
            java.time.Instant expiration = jwtService.extractExpiration(token.trim());
            tokenRevocationService.revoke(tokenId, expiration != null ? expiration : java.time.Instant.now());
        }
    }

    private RowResult processCsvRow(String line, int rowNumber, UUID defaultSchoolId) {
        RowResult rowResult = new RowResult();
        rowResult.setRowNumber(rowNumber);

        try {
            String[] columns = parseCsvLine(line);
            if (columns.length < 6) {
                rowResult.setSuccess(false);
                rowResult.setMessage("Expected at least 6 columns: schoolId,firstName,lastName,email,phone,password,role (password may be left empty)");
                return rowResult;
            }

            UUID schoolId = columns[0].isBlank()
                ? defaultSchoolId
                : UUID.fromString(columns[0].trim());
            // A CSV row must not be able to stamp a foreign school id onto a user.
            tenantGuard.assertSchoolAccessible(schoolId);
            String firstName = columns[1].trim();
            String lastName = columns[2].trim();
            String email = columns[3].trim().toLowerCase();
            String phone = columns[4].trim();
            String password = columns.length > 5 ? columns[5].trim() : "";
            boolean needsLink = password.isBlank();
            String roleValue = columns.length > 6 ? columns[6].trim() : "STAFF";

            if (email.isBlank() || firstName.isBlank() || lastName.isBlank()) {
                rowResult.setSuccess(false);
                rowResult.setMessage("First name, last name and email are required");
                rowResult.setEmail(email);
                return rowResult;
            }

            if (appUserRepository.existsByEmail(email)) {
                rowResult.setSuccess(false);
                rowResult.setMessage("User already exists");
                rowResult.setEmail(email);
                return rowResult;
            }

            AppUser user = AppUser.builder()
                .id(UUID.randomUUID())
                .schoolId(schoolId)
                .firstName(firstName)
                .lastName(lastName)
                .email(email)
                .phone(phone.isBlank() ? null : phone)
                .passwordHash(passwordEncoder.encode(needsLink ? randomPassword() : password))
                .role(com.mgps.user.entity.UserRole.valueOf(roleValue.toUpperCase()))
                .status(UserStatus.ACTIVE)
                .build();

            appUserRepository.save(user);
            rowResult.setSuccess(true);
            rowResult.setMessage(needsLink ? "Imported. Send a set-password link from User Management." : "Imported successfully");
            rowResult.setEmail(email);
            return rowResult;
        } catch (Exception ex) {
            rowResult.setSuccess(false);
            rowResult.setMessage("Failed to import row: " + ex.getMessage());
            return rowResult;
        }
    }

    private String[] parseCsvLine(String line) {
        return line.split(",", -1);
    }

    private UserProfile toProfile(AppUser user) {
        UserProfile profile = new UserProfile();
        profile.setUserId(user.getId());
        profile.setSchoolId(user.getSchoolId());
        profile.setFirstName(user.getFirstName());
        profile.setLastName(user.getLastName());
        profile.setEmail(user.getEmail());
        profile.setPhone(user.getPhone());
        profile.setRole(user.getRole());
        profile.setRoles(List.copyOf(user.getRoles()));
        profile.setAdditionalRoles(List.copyOf(user.getAdditionalRoles()));
        profile.setStatus(user.getStatus());
        profile.setLastLoginAt(user.getLastLoginAt());
        profile.setCreatedAt(user.getCreatedAt());
        profile.setUpdatedAt(user.getUpdatedAt());
        return profile;
    }

    /**
     * Only a platform super admin may hand out SUPER_ADMIN or create users that
     * belong to no school. Previously any USER_CREATE/USER_UPDATE holder (a
     * school admin) could create or promote a platform super admin.
     * Unauthenticated callers (first-run setup, internal jobs) are not checked here.
     */
    private void assertCallerMayAssign(UUID schoolId, UserRole role, java.util.Collection<UserRole> additionalRoles) {
        org.springframework.security.core.Authentication auth =
            org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser caller)) {
            return;
        }
        if (caller.hasRole(UserRole.SUPER_ADMIN)) {
            return;
        }
        boolean grantsHeadOffice = (role != null && role.isHeadOffice())
            || (additionalRoles != null && additionalRoles.stream().anyMatch(UserRole::isHeadOffice));
        if (grantsHeadOffice) {
            throw new org.springframework.security.access.AccessDeniedException("Only a super admin can give out head-office roles");
        }
        if (schoolId == null) {
            throw new org.springframework.security.access.AccessDeniedException("School users must belong to a school");
        }
    }

    private static String randomPassword() {
        byte[] raw = new byte[24];
        new java.security.SecureRandom().nextBytes(raw);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }
}
