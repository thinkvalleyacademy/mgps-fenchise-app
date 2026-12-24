package com.mgps.user.service;

import com.mgps.common.util.PiiMasking;
import com.mgps.mail.MailService;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Passwords are chosen by the person who uses them, never typed in by an admin.
 *
 * <p>An admin creates a one-time "set password" link for a user and shares it (for example
 * on WhatsApp). The link is valid for {@link #LINK_TTL} and only once; creating a new link
 * cancels any earlier one. Only a SHA-256 hash of the token is stored. Every signed-in user
 * can also change their own password.
 *
 * <p>A user's account exists in the master database and, for school users, in the school's
 * own database (same id, same hash). Both copies are updated together.
 */
@Service
public class PasswordService {

    private static final Logger log = LoggerFactory.getLogger(PasswordService.class);
    static final Duration LINK_TTL = Duration.ofHours(72);
    static final int MIN_LENGTH = 8;
    static final Duration FORGOT_TTL = Duration.ofHours(1);
    /** One forgot-password email per address per few minutes, whatever the caller does. */
    static final Duration FORGOT_GAP = Duration.ofMinutes(3);
    private final java.util.concurrent.ConcurrentHashMap<String, Long> lastForgot = new java.util.concurrent.ConcurrentHashMap<>();
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MailService mailService;

    private final AppUserRepository appUserRepository;
    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenantExecutionService;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;
    private final ActivityLogService activityLogService;
    private final TenantGuard tenantGuard;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean tableReady;

    public PasswordService(AppUserRepository appUserRepository, SchoolRepository schoolRepository,
                           TenantExecutionService tenantExecutionService, PasswordEncoder passwordEncoder,
                           JdbcTemplate jdbcTemplate, ActivityLogService activityLogService, TenantGuard tenantGuard) {
        this.appUserRepository = appUserRepository;
        this.schoolRepository = schoolRepository;
        this.tenantExecutionService = tenantExecutionService;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
        this.activityLogService = activityLogService;
        this.tenantGuard = tenantGuard;
    }

    public record SetPasswordLink(String token, LocalDateTime expiresAt, String firstName, String email) {}

    public record LinkStatus(boolean valid, String firstName, String reason) {}

    // ---------------------------------------------------------------- change own password

    public void changeOwnPassword(String currentPassword, String newPassword) {
        AuthenticatedUser principal = currentPrincipal();
        if (principal == null) {
            throw new BusinessLogicException("Sign in again to change your password");
        }
        validateNewPassword(newPassword);
        UUID userId = principal.getUserId();
        Optional<School> school = schoolOf(principal.getSchoolId());

        AppUser user = tenantExecutionService.inMaster(() -> appUserRepository.findById(userId))
            .or(() -> school.flatMap(s -> tenantExecutionService.inTenant(s, () -> appUserRepository.findById(userId))))
            .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessLogicException("Your current password is not correct");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessLogicException("Choose a password different from your current one");
        }
        writePassword(userId, school.orElse(null), passwordEncoder.encode(newPassword));
        audit(principal.getSchoolId(), userId, principal.getUsername(), "PASSWORD_CHANGED", userId, Map.of());
    }

    // ---------------------------------------------------------------- admin-created links

    public SetPasswordLink createLink(UUID userId, UUID schoolId) {
        AppUser user;
        if (schoolId == null) {
            // Head-office logins live only in master; only the super admin manages them.
            if (!tenantGuard.isSuperAdmin()) {
                throw new org.springframework.security.access.AccessDeniedException("Only a super admin can send links to head-office logins");
            }
            user = tenantExecutionService.inMaster(() -> appUserRepository.findById(userId))
                .filter(u -> u.getSchoolId() == null && u.getRole() != null && u.getRole().isHeadOffice())
                .orElseThrow(() -> new ResourceNotFoundException("Head-office login not found"));
        } else {
            tenantGuard.assertSchoolAccessible(schoolId);
            School school = schoolOf(schoolId).orElseThrow(() -> new ResourceNotFoundException("School not found"));
            user = tenantExecutionService.inTenant(school, () -> appUserRepository.findById(userId))
                .orElseThrow(() -> new ResourceNotFoundException("User not found in this school"));
            if (!schoolId.equals(user.getSchoolId())) {
                throw new ResourceNotFoundException("User not found in this school");
            }
        }
        if (user.getRoles().contains(UserRole.SUPER_ADMIN) && !tenantGuard.isSuperAdmin()) {
            throw new BusinessLogicException("Only a super admin can reset a super admin's password");
        }

        AuthenticatedUser actor = currentPrincipal();
        return issue(user, schoolId, LINK_TTL, actor != null ? actor.getUserId() : null, actor != null ? actor.getUsername() : null,
            "PASSWORD_LINK_CREATED");
    }

    /** Creates a one-time link (cancelling older ones) and records who asked for it. */
    private SetPasswordLink issue(AppUser user, UUID schoolId, Duration ttl, UUID actorId, String actorEmail, String action) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        LocalDateTime expiresAt = LocalDateTime.now().plus(ttl);
        UUID userId = user.getId();

        tenantExecutionService.inMaster(() -> {
            ensureTable();
            // Only the newest link works.
            jdbcTemplate.update("UPDATE password_set_tokens SET used_at = ? WHERE user_id = ? AND used_at IS NULL",
                Timestamp.valueOf(LocalDateTime.now()), userId);
            jdbcTemplate.update("""
                INSERT INTO password_set_tokens (token_hash, user_id, school_id, expires_at, created_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sha256(token), userId, schoolId, Timestamp.valueOf(expiresAt),
                actorId, Timestamp.valueOf(LocalDateTime.now()));
        });
        audit(schoolId, actorId, actorEmail, action, userId, Map.of("role", user.getRole().name()));
        return new SetPasswordLink(token, expiresAt, user.getFirstName(), user.getEmail());
    }

    // ---------------------------------------------------------------- by email

    public boolean emailEnabled() {
        return mailService != null && mailService.enabled();
    }

    public record EmailedLink(boolean sent, String sentTo, LocalDateTime expiresAt) {}

    /** Creates a set-password link and emails it to the person. The admin never sees the link. */
    public EmailedLink emailLink(UUID userId, UUID schoolId, boolean isNew) {
        if (mailService == null || !mailService.enabled()) {
            throw new BusinessLogicException("Email is not set up yet. Copy the link or send it on WhatsApp instead.");
        }
        SetPasswordLink link = createLink(userId, schoolId);
        if (!MailService.looksLikeEmail(link.email())) {
            throw new BusinessLogicException("This login has no email address to send to. Copy the link instead.");
        }
        String school = schoolOf(schoolId).map(School::getName).orElse("head office");
        String hello = "Hello" + (link.firstName() != null && !link.firstName().isBlank() ? " " + link.firstName() : "") + ",";
        List<String> body = isNew
            ? List.of(hello, "A login has been made for you on the " + school + " portal. Choose your password with the button below, then sign in with this email address.",
                "The link works once and expires in 3 days.")
            : List.of(hello, "Use the button below to choose a new password for the " + school + " portal.",
                "The link works once and expires in 3 days. If you did not expect this, you can ignore this email.");
        boolean sent = mailService.send(link.email(), isNew ? "Your " + school + " login" : "Set your password",
            body, "Choose my password", setPasswordUrl(link.token()));
        if (!sent) {
            throw new BusinessLogicException("The email could not be sent just now. Copy the link or send it on WhatsApp instead.");
        }
        return new EmailedLink(true, PiiMasking.maskEmail(link.email()), link.expiresAt());
    }

    /**
     * Public "forgot password": emails a one-hour link if the address belongs to an active login.
     * Says nothing either way, so the page cannot be used to find out who has a login.
     */
    public void forgot(String email) {
        if (mailService == null || !mailService.enabled() || !MailService.looksLikeEmail(email)) return;
        String key = email.trim().toLowerCase(java.util.Locale.ROOT);
        Long last = lastForgot.get(key);
        long now = System.currentTimeMillis();
        if (last != null && now - last < FORGOT_GAP.toMillis()) return;
        lastForgot.put(key, now);
        if (lastForgot.size() > 10_000) lastForgot.clear();

        Optional<AppUser> found = tenantExecutionService.inMaster(() -> appUserRepository.findByEmail(key)
            .or(() -> appUserRepository.findByEmail(email.trim())));
        if (found.isEmpty() || found.get().getStatus() != com.mgps.user.entity.UserStatus.ACTIVE) {
            log.info("Forgot-password request for an address with no active login");
            return;
        }
        AppUser user = found.get();
        UUID schoolId = user.getSchoolId();
        if (schoolId != null && schoolOf(schoolId).isEmpty()) return;
        SetPasswordLink link = issue(user, schoolId, FORGOT_TTL, user.getId(), user.getEmail(), "PASSWORD_RESET_REQUESTED");
        mailService.send(user.getEmail(), "Reset your password", List.of(
                "Hello" + (user.getFirstName() != null ? " " + user.getFirstName() : "") + ",",
                "Someone asked to reset the password for this email address on the Think Valley Academy Franchise Console. Use the button below to choose a new one.",
                "The link works once and expires in 1 hour. If you did not ask for this, ignore this email: your password stays the same."),
            "Choose a new password", setPasswordUrl(link.token()));
    }

    private String setPasswordUrl(String token) {
        return mailService.url("/set-password?token=" + java.net.URLEncoder.encode(token, StandardCharsets.UTF_8));
    }

    public LinkStatus checkLink(String token) {
        Optional<TokenRow> row = findToken(token);
        if (row.isEmpty()) {
            return new LinkStatus(false, null, "This link is not valid. Ask your school admin for a new one.");
        }
        TokenRow t = row.get();
        if (t.usedAt() != null) {
            return new LinkStatus(false, null, "This link has already been used or replaced. Ask your school admin for a new one.");
        }
        if (t.expiresAt().isBefore(LocalDateTime.now())) {
            return new LinkStatus(false, null, "This link has expired. Ask your school admin for a new one.");
        }
        String firstName = loadUser(t).map(AppUser::getFirstName).orElse(null);
        return new LinkStatus(true, firstName, null);
    }

    public void setPasswordWithLink(String token, String newPassword) {
        LinkStatus status = checkLink(token);
        if (!status.valid()) {
            throw new BusinessLogicException(status.reason());
        }
        validateNewPassword(newPassword);
        TokenRow t = findToken(token).orElseThrow();
        // Claim the token first so two submissions can't both succeed.
        int claimed = tenantExecutionService.inMaster(() -> jdbcTemplate.update(
            "UPDATE password_set_tokens SET used_at = ? WHERE token_hash = ? AND used_at IS NULL",
            Timestamp.valueOf(LocalDateTime.now()), sha256(token)));
        if (claimed != 1) {
            throw new BusinessLogicException("This link has already been used. Ask your school admin for a new one.");
        }
        AppUser user = loadUser(t).orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        writePassword(user.getId(), schoolOf(t.schoolId()).orElse(null), passwordEncoder.encode(newPassword));
        audit(t.schoolId(), user.getId(), user.getEmail(), "PASSWORD_SET_WITH_LINK", user.getId(), Map.of());
    }

    // ---------------------------------------------------------------- helpers


    static void validateNewPassword(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw new BusinessLogicException("Use at least " + MIN_LENGTH + " characters");
        }
        if (password.length() > 128) {
            throw new BusinessLogicException("Use at most 128 characters");
        }
        boolean letter = password.chars().anyMatch(Character::isLetter);
        boolean digit = password.chars().anyMatch(Character::isDigit);
        if (!letter || !digit) {
            throw new BusinessLogicException("Use at least one letter and one number");
        }
    }

    private void writePassword(UUID userId, School school, String hash) {
        boolean updated = Boolean.TRUE.equals(tenantExecutionService.inMaster(() -> updateHash(userId, hash)));
        if (school != null) {
            updated |= Boolean.TRUE.equals(tenantExecutionService.inTenant(school, () -> updateHash(userId, hash)));
        }
        if (!updated) {
            throw new ResourceNotFoundException("Account not found");
        }
    }

    private boolean updateHash(UUID userId, String hash) {
        return appUserRepository.findById(userId).map(u -> {
            u.setPasswordHash(hash);
            appUserRepository.save(u);
            return true;
        }).orElse(false);
    }

    private Optional<AppUser> loadUser(TokenRow t) {
        Optional<School> school = schoolOf(t.schoolId());
        return school.flatMap(s -> tenantExecutionService.inTenant(s, () -> appUserRepository.findById(t.userId())))
            .or(() -> tenantExecutionService.inMaster(() -> appUserRepository.findById(t.userId())));
    }

    private Optional<School> schoolOf(UUID schoolId) {
        if (schoolId == null) {
            return Optional.empty();
        }
        return tenantExecutionService.inMaster(() -> schoolRepository.findById(schoolId));
    }

    private record TokenRow(UUID userId, UUID schoolId, LocalDateTime expiresAt, LocalDateTime usedAt) {}

    private Optional<TokenRow> findToken(String token) {
        if (token == null || token.isBlank() || token.length() > 100) {
            return Optional.empty();
        }
        return tenantExecutionService.inMaster(() -> {
            ensureTable();
            List<TokenRow> rows = jdbcTemplate.query(
                "SELECT user_id, school_id, expires_at, used_at FROM password_set_tokens WHERE token_hash = ?",
                (rs, n) -> new TokenRow(
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("school_id", UUID.class),
                    rs.getTimestamp("expires_at").toLocalDateTime(),
                    rs.getTimestamp("used_at") != null ? rs.getTimestamp("used_at").toLocalDateTime() : null),
                sha256(token));
            return rows.stream().findFirst();
        });
    }

    private void ensureTable() {
        if (tableReady) {
            return;
        }
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS password_set_tokens (
                token_hash  VARCHAR(64) PRIMARY KEY,
                user_id     UUID NOT NULL,
                school_id   UUID,
                expires_at  TIMESTAMP NOT NULL,
                used_at     TIMESTAMP,
                created_by  UUID,
                created_at  TIMESTAMP NOT NULL
            )""");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_password_set_tokens_user ON password_set_tokens(user_id)");
        tableReady = true;
    }

    private void audit(UUID schoolId, UUID actorId, String actorEmail, String action, UUID userId, Map<String, ?> details) {
        try {
            tenantExecutionService.inMaster(() -> activityLogService.record(
                schoolId, actorId, actorEmail, action, "APP_USER", userId, details));
            schoolOf(schoolId).ifPresent(s -> tenantExecutionService.inTenant(s, () -> activityLogService.record(
                schoolId, actorId, actorEmail, action, "APP_USER", userId, details)));
        } catch (RuntimeException ex) {
            log.warn("Could not record {} for user {}", action, userId, ex);
        }
    }

    private static AuthenticatedUser currentPrincipal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser user ? user : null;
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
