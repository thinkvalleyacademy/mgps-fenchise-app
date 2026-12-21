package com.mgps.user.twofactor;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Two-step sign-in with an authenticator app. Optional for every login. When it is on,
 * a correct password only earns a five-minute challenge; the code (or a one-time backup
 * code) turns it into a session.
 */
@Service
public class TwoFactorService {

    public record Status(boolean enabled, int backupCodesLeft, LocalDateTime enabledAt) {}
    public record Setup(String secret, String otpauthUrl) {}
    /** Who a pending challenge is for, and which database they signed in against. */
    public record Challenge(UUID userId, UUID schoolId, Instant expiresAt, int attempts) {}

    private static final int BACKUP_CODES = 8;
    private static final int MAX_ATTEMPTS = 5;
    private static final long CHALLENGE_SECONDS = 300;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TwoFactorRepository records;
    private final AppUserRepository users;
    private final TenantExecutionService tenants;
    private final TenantGuard tenantGuard;
    private final PasswordEncoder passwordEncoder;
    private final ActivityLogService activityLog;
    private final TransactionTemplate tx;
    private final Map<String, Challenge> challenges = new ConcurrentHashMap<>();

    public TwoFactorService(TwoFactorRepository records, AppUserRepository users, TenantExecutionService tenants,
                            TenantGuard tenantGuard, PasswordEncoder passwordEncoder, ActivityLogService activityLog,
                            PlatformTransactionManager txManager) {
        this.records = records;
        this.users = users;
        this.tenants = tenants;
        this.tenantGuard = tenantGuard;
        this.passwordEncoder = passwordEncoder;
        this.activityLog = activityLog;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------ the signed-in user

    public Status status() {
        AuthenticatedUser me = me();
        return find(me.getUserId())
            .map(r -> new Status(r.isEnabled(), r.isEnabled() ? count(r.getBackupCodes()) : 0, r.getEnabledAt()))
            .orElse(new Status(false, 0, null));
    }

    public Setup beginSetup() {
        AuthenticatedUser me = me();
        String secret = Totp.newSecret();
        inMasterTx(() -> {
            TwoFactorRecord r = records.findById(me.getUserId()).orElseGet(() -> new TwoFactorRecord(me.getUserId()));
            if (r.isEnabled()) {
                throw new BusinessLogicException("Two-step sign-in is already on. Turn it off first to move to a new phone.");
            }
            r.setPendingSecret(secret);
            records.save(r);
            return null;
        });
        String label = URLEncoder.encode("MGPS:" + me.getUsername(), StandardCharsets.UTF_8).replace("+", "%20");
        return new Setup(secret, "otpauth://totp/" + label + "?secret=" + secret + "&issuer=MGPS&digits=6&period=30");
    }

    /** Confirms the app shows the right code, turns it on and returns the backup codes (shown once). */
    public List<String> enable(String code) {
        AuthenticatedUser me = me();
        List<String> codes = newBackupCodes();
        inMasterTx(() -> {
            TwoFactorRecord r = records.findById(me.getUserId())
                .orElseThrow(() -> new BusinessLogicException("Start the set-up first"));
            if (r.isEnabled()) {
                throw new BusinessLogicException("Two-step sign-in is already on");
            }
            long step = Totp.match(r.getPendingSecret(), clean(code), Instant.now().getEpochSecond(), -1);
            if (step < 0) {
                throw new BusinessLogicException("That code doesn’t match. Check the phone’s time is set automatically and try the newest code.");
            }
            r.setSecret(r.getPendingSecret());
            r.setPendingSecret(null);
            r.setEnabled(true);
            r.setLastUsedStep(step);
            r.setEnabledAt(LocalDateTime.now());
            r.setBackupCodes(codes.stream().map(TwoFactorService::hash).collect(Collectors.joining(",")));
            records.save(r);
            return null;
        });
        audit(me.getSchoolId(), me, "TWO_FACTOR_ENABLED", me.getUserId());
        return codes;
    }

    /** Turning it off needs the password and a current code, so a borrowed session can't. */
    public void disable(String password, String code) {
        AuthenticatedUser me = me();
        AppUser user = tenants.inMaster(() -> users.findById(me.getUserId()))
            .orElseThrow(() -> new ResourceNotFoundException("Account not found"));
        if (password == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessLogicException("Your password is not right");
        }
        inMasterTx(() -> {
            TwoFactorRecord r = records.findById(me.getUserId()).filter(TwoFactorRecord::isEnabled)
                .orElseThrow(() -> new BusinessLogicException("Two-step sign-in is not on"));
            if (!acceptCode(r, code)) {
                throw new BusinessLogicException("That code doesn’t match");
            }
            records.delete(r);
            return null;
        });
        audit(me.getSchoolId(), me, "TWO_FACTOR_DISABLED", me.getUserId());
    }

    // ------------------------------------------------------------------ admins

    /** For a person who lost their phone and backup codes. Recorded in the audit log. */
    public void adminReset(UUID userId, UUID schoolId) {
        AuthenticatedUser me = me();
        AppUser target = tenants.inMaster(() -> users.findById(userId))
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (schoolId == null || target.getSchoolId() == null) {
            if (!tenantGuard.isSuperAdmin()) {
                throw new AccessDeniedException("Only a super admin can reset a head-office login");
            }
        } else {
            tenantGuard.assertSchoolAccessible(schoolId);
            if (!schoolId.equals(target.getSchoolId())) {
                throw new ResourceNotFoundException("User not found in this school");
            }
        }
        if (target.getRoles().contains(com.mgps.user.entity.UserRole.SUPER_ADMIN) && !tenantGuard.isSuperAdmin()) {
            throw new AccessDeniedException("Only a super admin can reset a super admin");
        }
        boolean had = Boolean.TRUE.equals(inMasterTx(() -> {
            Optional<TwoFactorRecord> r = records.findById(userId);
            r.ifPresent(records::delete);
            return r.isPresent();
        }));
        if (!had) {
            throw new BusinessLogicException("Two-step sign-in is not on for this login");
        }
        audit(target.getSchoolId(), me, "TWO_FACTOR_RESET_BY_ADMIN", userId);
    }

    // ------------------------------------------------------------------ sign-in

    public boolean isEnabled(UUID userId) {
        return find(userId).map(TwoFactorRecord::isEnabled).orElse(false);
    }

    public String createChallenge(UUID userId, UUID schoolId) {
        challenges.values().removeIf(c -> c.expiresAt().isBefore(Instant.now()));
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        challenges.put(hash(token), new Challenge(userId, schoolId, Instant.now().plusSeconds(CHALLENGE_SECONDS), 0));
        return token;
    }

    /** Checks the code for a challenge; returns who signed in. Five wrong codes end the challenge. */
    public Challenge completeChallenge(String token, String code) {
        String key = token == null ? "" : hash(token);
        Challenge c = challenges.get(key);
        if (c == null || c.expiresAt().isBefore(Instant.now())) {
            challenges.remove(key);
            throw new BusinessLogicException("This sign-in step has ended or timed out. Enter your password again.");
        }
        boolean ok = Boolean.TRUE.equals(inMasterTx(() -> records.findById(c.userId())
            .filter(TwoFactorRecord::isEnabled).map(r -> acceptCode(r, code)).orElse(false)));
        if (!ok) {
            Challenge next = new Challenge(c.userId(), c.schoolId(), c.expiresAt(), c.attempts() + 1);
            if (next.attempts() >= MAX_ATTEMPTS) {
                challenges.remove(key);
                tenants.inMaster(() -> activityLog.record(c.schoolId(), c.userId(), null, "TWO_FACTOR_LOCKED_OUT", "APP_USER", c.userId(), Map.of()));
                throw new BusinessLogicException("Too many wrong codes. Enter your password again.");
            }
            challenges.put(key, next);
            throw new BusinessLogicException("That code doesn’t match. Try the newest code in your app.");
        }
        challenges.remove(key);
        return c;
    }

    // ------------------------------------------------------------------ helpers

    /** A 6-digit app code (not reused), or an unused backup code, which is then spent. Saves the record. */
    private boolean acceptCode(TwoFactorRecord r, String raw) {
        String code = clean(raw);
        long step = Totp.match(r.getSecret(), code, Instant.now().getEpochSecond(), r.getLastUsedStep());
        if (step >= 0) {
            r.setLastUsedStep(step);
            records.save(r);
            return true;
        }
        if (code.length() == 8 && r.getBackupCodes() != null) {
            String h = hash(code);
            List<String> left = new ArrayList<>(Arrays.asList(r.getBackupCodes().split(",")));
            if (left.remove(h)) {
                r.setBackupCodes(String.join(",", left));
                records.save(r);
                return true;
            }
        }
        return false;
    }

    private Optional<TwoFactorRecord> find(UUID userId) {
        return tenants.inMaster(() -> records.findById(userId));
    }

    private <T> T inMasterTx(java.util.function.Supplier<T> work) {
        return tenants.inMaster(() -> tx.execute(status -> work.get()));
    }

    private void audit(UUID schoolId, AuthenticatedUser actor, String action, UUID userId) {
        tenants.inMaster(() -> activityLog.record(schoolId, actor.getUserId(), actor.getUsername(), action, "APP_USER", userId, Map.of()));
    }

    private static AuthenticatedUser me() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser u) {
            return u;
        }
        throw new AccessDeniedException("Sign in first");
    }

    private static String clean(String code) {
        return code == null ? "" : code.replaceAll("[\\s-]", "").toUpperCase();
    }

    private static int count(String csv) {
        return csv == null || csv.isBlank() ? 0 : csv.split(",").length;
    }

    private static List<String> newBackupCodes() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        List<String> out = new ArrayList<>();
        for (int i = 0; i < BACKUP_CODES; i++) {
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < 8; j++) {
                b.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
            }
            out.add(b.toString());
        }
        return out;
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
