package com.mgps.headoffice.settings;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Settings head office sets once for the whole franchise (#45). Branches inherit the branch
 * defaults (school colour) until they choose their own; invoices use the seller details.
 */
@Service
public class HoSettingsService {

    /** Every key there is, in the order the screen shows them. */
    public static final List<String> KEYS = List.of(
        "organisationName", "supportPhone", "supportEmail",
        "sellerGstin", "sellerAddress", "sac",
        "defaultThemeColor",
        // AI assistant (step 3): off until head office turns it on, then only for the branches listed.
        "aiEnabled", "aiBranches", "aiDailyPerUser", "aiDailyTotal",
        "aiMonthlyBudgetUsd", "aiPriceInputUsdPerM", "aiPriceOutputUsdPerM",
        // Outside AI apps (Claude Desktop, Gemini CLI...) signing in to the MCP tools (step 8): off until turned on.
        "aiExternalClients");
    /** What any signed-in user may read: names and contacts, and the colour branches inherit. */
    public static final Set<String> PUBLIC_KEYS = Set.of("organisationName", "supportPhone", "supportEmail", "defaultThemeColor");

    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z]Z[0-9A-Z]$");
    private static final Pattern SAC = Pattern.compile("^[0-9]{4,8}$");
    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final Pattern PHONE = Pattern.compile("^[0-9+ ()-]{6,20}$");
    private static final Pattern WHOLE = Pattern.compile("^[0-9]{1,5}$");
    private static final Pattern DECIMAL = Pattern.compile("^[0-9]{1,6}(\\.[0-9]{1,4})?$");
    private static final Pattern IDS = Pattern.compile("^([0-9a-fA-F-]{36})(,[0-9a-fA-F-]{36})*$");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final HoSettingRepository repo;
    private final TenantExecutionService tenants;
    private final ActivityLogService activityLog;

    public HoSettingsService(HoSettingRepository repo, TenantExecutionService tenants, ActivityLogService activityLog) {
        this.repo = repo;
        this.tenants = tenants;
        this.activityLog = activityLog;
    }

    public Map<String, String> all() {
        Map<String, String> stored = tenants.inMaster(() -> {
            Map<String, String> m = new HashMap<>();
            repo.findAll().forEach(s -> m.put(s.key, s.value));
            return m;
        });
        Map<String, String> out = new LinkedHashMap<>();
        KEYS.forEach(k -> out.put(k, stored.get(k)));
        return out;
    }

    public Map<String, String> publicView() {
        Map<String, String> out = new LinkedHashMap<>();
        all().forEach((k, v) -> { if (PUBLIC_KEYS.contains(k)) out.put(k, v); });
        return out;
    }

    /** One setting, or null when head office has not set it. */
    public String get(String key) {
        try {
            return all().get(key);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Saves the keys given (blank clears one); unknown keys and bad values are refused before anything is saved. */
    public Map<String, String> update(Map<String, String> changes) {
        if (changes == null || changes.isEmpty()) return all();
        Map<String, String> clean = new LinkedHashMap<>();
        for (var e : changes.entrySet()) {
            if (!KEYS.contains(e.getKey())) throw new BusinessLogicException("Unknown setting: " + e.getKey());
            String v = e.getValue() == null ? "" : e.getValue().trim();
            if ("sellerGstin".equals(e.getKey())) v = v.toUpperCase();
            if (!v.isEmpty()) validate(e.getKey(), v);
            clean.put(e.getKey(), v.isEmpty() ? null : v);
        }
        Map<String, String> before = all();
        UUID actor = currentUserId();
        tenants.inMaster(() -> {
            for (var e : clean.entrySet()) {
                HoSetting s = repo.findById(e.getKey()).orElseGet(() -> new HoSetting(e.getKey(), null));
                s.value = e.getValue();
                s.updatedAt = LocalDateTime.now();
                s.updatedBy = actor;
                repo.save(s);
            }
            Map<String, Object> details = new LinkedHashMap<>();
            clean.forEach((k, v) -> {
                if (!Objects.equals(before.get(k), v)) details.put(k, (before.get(k) == null ? "(none)" : before.get(k)) + " → " + (v == null ? "(none)" : v));
            });
            if (!details.isEmpty()) activityLog.recordByCurrentUser(null, "HO_SETTINGS_CHANGED", "SETTINGS", null, details);
        });
        return all();
    }

    private static void validate(String key, String v) {
        switch (key) {
            case "sellerGstin" -> { if (!GSTIN.matcher(v).matches()) throw new BusinessLogicException("The GSTIN should be 15 characters, like 09ABCDE1234F1Z5"); }
            case "sac" -> { if (!SAC.matcher(v).matches()) throw new BusinessLogicException("The SAC should be 4 to 8 digits, like 998431"); }
            case "defaultThemeColor" -> { if (!COLOR.matcher(v).matches()) throw new BusinessLogicException("Pick a colour like #1e6fd9"); }
            case "supportPhone" -> { if (!PHONE.matcher(v).matches()) throw new BusinessLogicException("Enter a phone number with digits only"); }
            case "aiEnabled" -> { if (!v.equals("true") && !v.equals("false")) throw new BusinessLogicException("aiEnabled is true or false"); }
            case "aiExternalClients" -> { if (!v.equals("true") && !v.equals("false")) throw new BusinessLogicException("aiExternalClients is true or false"); }
            case "aiBranches" -> { if (!IDS.matcher(v.replace(" ", "")).matches()) throw new BusinessLogicException("Pick the branches from the list"); }
            case "aiDailyPerUser", "aiDailyTotal" -> { if (!WHOLE.matcher(v).matches()) throw new BusinessLogicException("Enter a whole number, like 20"); }
            case "aiMonthlyBudgetUsd", "aiPriceInputUsdPerM", "aiPriceOutputUsdPerM" -> { if (!DECIMAL.matcher(v).matches()) throw new BusinessLogicException("Enter an amount in US dollars, like 0.10"); }
            case "supportEmail" -> { if (!EMAIL.matcher(v).matches()) throw new BusinessLogicException("Enter an email address like help@example.com"); }
            default -> { if (v.length() > ("sellerAddress".equals(key) ? 400 : 120)) throw new BusinessLogicException("That is too long"); }
        }
    }

    private static UUID currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser u ? u.getUserId() : null;
    }
}
