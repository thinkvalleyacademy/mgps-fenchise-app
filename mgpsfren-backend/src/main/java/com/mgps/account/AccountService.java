package com.mgps.account;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.dto.UserDtos.UserUpdateRequest;
import com.mgps.user.entity.AppUser;
import com.mgps.user.repository.AppUserRepository;
import com.mgps.user.security.AuthenticatedUser;
import com.mgps.user.service.UserService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * "My account" for every role: own details, notification and language preferences, and the
 * school's contact details for help. Preferences live in the master database; a login's
 * name and phone are kept in master and in their school's database, like every user edit.
 */
@Service
public class AccountService {

    public static final Set<String> LANGUAGES = Set.of("en", "hi");

    private final UserPreferencesRepository preferences;
    private final AppUserRepository users;
    private final SchoolRepository schools;
    private final UserService userService;
    private final TenantExecutionService tenants;
    private final ActivityLogService activityLog;
    private final TransactionTemplate tx;

    public AccountService(UserPreferencesRepository preferences, AppUserRepository users, SchoolRepository schools,
                          UserService userService, TenantExecutionService tenants, ActivityLogService activityLog,
                          PlatformTransactionManager transactionManager) {
        this.preferences = preferences;
        this.users = users;
        this.schools = schools;
        this.userService = userService;
        this.tenants = tenants;
        this.activityLog = activityLog;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record Preferences(String language, boolean attendanceAlerts, boolean feeReminders, boolean messageAlerts) {
        static Preferences of(UserPreferences p) {
            return new Preferences(p.getLanguage(), p.isAttendanceAlerts(), p.isFeeReminders(), p.isMessageAlerts());
        }
    }

    public record SchoolContact(String name, String city, String phone, String email, String address) {
    }

    public record Account(UUID userId, String firstName, String lastName, String email, String phone,
                         List<String> roles, LocalDateTime lastLoginAt, LocalDateTime memberSince,
                         SchoolContact school, Preferences preferences) {
    }

    public record ProfileUpdate(String firstName, String lastName, String phone) {
    }

    public record PreferencesUpdate(String language, Boolean attendanceAlerts, Boolean feeReminders, Boolean messageAlerts) {
    }

    public Account account() {
        AuthenticatedUser me = me();
        AppUser user = inMasterTx(() -> users.findById(me.getUserId()))
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        SchoolContact school = me.getSchoolId() == null ? null : inMasterTx(() -> schools.findById(me.getSchoolId())
            .map(s -> new SchoolContact(s.getName(), s.getCity(), s.getAdminPhone(), s.getAdminEmail(),
                String.join(", ", java.util.stream.Stream.of(s.getAddress(), s.getCity(), s.getState(), s.getPostalCode())
                    .filter(x -> x != null && !x.isBlank()).toList())))
            .orElse(null));
        List<String> roles = me.getRoles().stream().map(Enum::name).sorted().toList();
        return new Account(user.getId(), user.getFirstName(), user.getLastName(), user.getEmail(), user.getPhone(),
            roles, user.getLastLoginAt(), user.getCreatedAt(), school, preferencesOf(me.getUserId()));
    }

    /** Your own name and phone. Email is the sign-in name and is changed by an admin. */
    public Account updateProfile(ProfileUpdate update) {
        AuthenticatedUser me = me();
        String first = required(update.firstName(), "First name");
        String last = update.lastName() == null ? "" : update.lastName().trim();
        String phone = normalisePhone(update.phone());
        if (first.length() > 100 || last.length() > 100) {
            throw new BusinessLogicException("Names can be at most 100 characters");
        }
        UserUpdateRequest request = new UserUpdateRequest();
        request.setSchoolId(me.getSchoolId());
        request.setFirstName(first);
        request.setLastName(last);
        request.setPhone(phone == null ? "" : phone);
        userService.updateUser(me.getUserId(), request);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("fields", "name, phone");
        tenants.inMaster(() -> activityLog.record(me.getSchoolId(), me.getUserId(), me.getUsername(), "PROFILE_UPDATED",
            "APP_USER", me.getUserId(), details));
        return account();
    }

    public Preferences updatePreferences(PreferencesUpdate update) {
        AuthenticatedUser me = me();
        if (update.language() != null && !LANGUAGES.contains(update.language())) {
            throw new BusinessLogicException("Language should be English (en) or Hindi (hi)");
        }
        return inMasterTx(() -> {
            UserPreferences p = preferences.findById(me.getUserId()).orElseGet(() -> new UserPreferences(me.getUserId()));
            p.update(update.language(), update.attendanceAlerts(), update.feeReminders(), update.messageAlerts());
            return Preferences.of(preferences.save(p));
        });
    }

    public Preferences preferencesOf(UUID userId) {
        return inMasterTx(() -> preferences.findById(userId).map(Preferences::of)
            .orElse(new Preferences("en", true, true, true)));
    }

    /**
     * Whether this user turned off alerts of this kind. Notices from the school and anything
     * without a category always arrive.
     */
    public boolean isMuted(UUID userId, String category) {
        if (userId == null || category == null) return false;
        Preferences p = preferencesOf(userId);
        return switch (category) {
            case "ATTENDANCE" -> !p.attendanceAlerts();
            case "FEES" -> !p.feeReminders();
            case "MESSAGE" -> !p.messageAlerts();
            default -> false;
        };
    }

    static String normalisePhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        if (digits.length() == 11 && digits.startsWith("0")) digits = digits.substring(1);
        if (digits.length() != 10) {
            throw new BusinessLogicException("Phone should have 10 digits");
        }
        return digits;
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw new BusinessLogicException(label + " is required");
        return value.trim();
    }

    private <T> T inMasterTx(Supplier<T> work) {
        return tenants.inMaster(() -> tx.execute(status -> work.get()));
    }

    private static AuthenticatedUser me() {
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (principal instanceof AuthenticatedUser user) return user;
        throw new BusinessLogicException("Sign in to see your account");
    }
}
