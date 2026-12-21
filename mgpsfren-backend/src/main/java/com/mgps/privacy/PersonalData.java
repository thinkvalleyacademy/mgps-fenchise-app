package com.mgps.privacy;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Personal data rules (checklist X-P0-5).
 *
 * <ul>
 *   <li>Phone numbers leave the server masked, keeping the last four digits so office staff
 *       can still recognise and search a number. The full number is revealed one child at a
 *       time through an audit-logged endpoint.</li>
 *   <li>Lists of individual children (each child's dues, low-attendance children) are only
 *       sent to callers with {@code PERSONAL_DATA_VIEW}: school admins, principals and
 *       accountants. Head office sees totals per school and class.</li>
 * </ul>
 */
public final class PersonalData {

    public static final String PERMISSION = "PERSONAL_DATA_VIEW";
    public static final char MASK = '•';

    private PersonalData() {}

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return phone;
        }
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() <= 4) {
            return "••••";
        }
        return "•".repeat(Math.min(6, digits.length() - 4)) + digits.substring(digits.length() - 4);
    }

    /** True for a value the server masked; such values must never be saved back. */
    public static boolean isMasked(String value) {
        return value != null && value.indexOf(MASK) >= 0;
    }

    public static boolean callerMaySeeIndividuals() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        for (GrantedAuthority a : auth.getAuthorities()) {
            if (PERMISSION.equals(a.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}
