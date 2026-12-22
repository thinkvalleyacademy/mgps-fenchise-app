package com.mgps.billing;

import com.mgps.common.exception.BusinessLogicException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Franchise billing (#39): cycles, GST, invoice numbers, reminders. No payment gateway: payments are recorded by hand. */
public final class BillingRules {
    private BillingRules() {}

    public enum Cycle {
        MONTHLY(1, "Monthly"), QUARTERLY(3, "Quarterly"), HALF_YEARLY(6, "Half-yearly"), YEARLY(12, "Yearly");
        public final int months;
        public final String label;
        Cycle(int months, String label) { this.months = months; this.label = label; }
        public static Cycle of(String s) {
            if (s == null || s.isBlank()) return MONTHLY;
            try { return valueOf(s.trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException e) { throw new BusinessLogicException("Billing cycle should be monthly, quarterly, half-yearly or yearly"); }
        }
    }

    /** Stored states. "Overdue" is worked out from the invoices, never stored. */
    public static final List<String> SUBSCRIPTION_STATES = List.of("TRIAL", "ACTIVE", "CANCELLED");
    public static final List<String> INVOICE_STATES = List.of("DUE", "PARTIAL", "PAID", "VOID");
    public static final Map<String, String> METHODS = Map.of("UPI", "UPI", "BANK", "Bank transfer", "CHEQUE", "Cheque", "CASH", "Cash");

    /** The app modules a plan can include; descriptive, shown on plan cards and invoices. */
    public static final List<String> MODULES = List.of("Admissions & students", "Attendance", "Daily diary", "Fees & receipts", "Examinations & report cards",
        "Curriculum planner", "Timetable", "Communication & circulars", "Parent app", "Calendar", "Enquiries", "Reports");

    public static final BigDecimal DEFAULT_GST = new BigDecimal("18");
    public static final int RENEW_DAYS_AHEAD = 7;
    public static final int PAYMENT_DAYS = 7;

    public static BigDecimal money(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal amountFor(BigDecimal monthlyPrice, Cycle cycle) {
        return money(money(monthlyPrice).multiply(BigDecimal.valueOf(cycle.months)));
    }

    public static BigDecimal gstRate(BigDecimal r) {
        if (r == null) return DEFAULT_GST;
        if (r.signum() < 0 || r.compareTo(new BigDecimal("28")) > 0) throw new BusinessLogicException("GST rate should be between 0 and 28%");
        return r.setScale(2, RoundingMode.HALF_UP);
    }

    /** Taxable amount split into CGST+SGST (same state) or IGST (other state). */
    public record Tax(BigDecimal taxable, BigDecimal rate, BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal total, boolean intraState) {}

    public static Tax tax(BigDecimal taxable, BigDecimal rate, boolean intraState) {
        BigDecimal t = money(taxable);
        BigDecimal gst = money(t.multiply(rate).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
        if (intraState) {
            BigDecimal half = money(gst.divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP));
            BigDecimal other = gst.subtract(half);
            return new Tax(t, rate, half, other, BigDecimal.ZERO.setScale(2), money(t.add(gst)), true);
        }
        return new Tax(t, rate, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), gst, money(t.add(gst)), false);
    }

    /** Same state as head office? By the branch's GSTIN when it has one, otherwise by the state's name. */
    public static boolean intraState(String branchGstin, String branchState, String homeCode, String homeState) {
        if (branchGstin != null && branchGstin.length() >= 2) return branchGstin.substring(0, 2).equals(homeCode);
        if (branchState == null || branchState.isBlank()) return true;
        return branchState.trim().equalsIgnoreCase(homeState == null ? "" : homeState.trim());
    }

    /** Last day of a period that starts on {@code start}. */
    public static LocalDate periodEnd(LocalDate start, Cycle cycle) {
        return start.plusMonths(cycle.months).minusDays(1);
    }

    /** Pay within a week of the invoice, but never before the period starts. */
    public static LocalDate dueOn(LocalDate issued, LocalDate periodStart) {
        LocalDate d = issued.plusDays(PAYMENT_DAYS);
        return periodStart.isAfter(d) ? periodStart : d;
    }

    /** "2026-27" for any day from 1 Apr 2026 to 31 Mar 2027. */
    public static String financialYear(LocalDate d) {
        int y = d.getMonthValue() >= 4 ? d.getYear() : d.getYear() - 1;
        return y + "-" + String.format("%02d", (y + 1) % 100);
    }

    public static String invoiceNumber(LocalDate issued, int seq) {
        return "MGPS/" + financialYear(issued) + "/" + String.format("%04d", seq);
    }

    /** The UTR / transaction number is required for UPI, bank and cheque; it is how the payment is traced. */
    public static String reference(String method, String raw) {
        String m = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        if (!METHODS.containsKey(m)) throw new BusinessLogicException("Choose how it was paid: UPI, bank transfer, cheque or cash");
        String r = raw == null ? "" : raw.trim().replaceAll("\\s+", "");
        if (m.equals("CASH")) return r.isEmpty() ? null : cut(r, 40);
        if (r.length() < 6) throw new BusinessLogicException(m.equals("CHEQUE") ? "Enter the cheque number" : "Enter the transaction / UTR number (at least 6 characters)");
        if (!r.matches("[A-Za-z0-9/-]{6,40}")) throw new BusinessLogicException("The transaction number should be letters and digits only");
        return r.toUpperCase(Locale.ROOT);
    }

    public static BigDecimal paymentAmount(BigDecimal amount, BigDecimal outstanding) {
        BigDecimal a = money(amount);
        if (a.signum() <= 0) throw new BusinessLogicException("Enter the amount received");
        if (a.compareTo(outstanding) > 0) throw new BusinessLogicException("That is more than the ₹" + outstanding.toPlainString() + " still due on this invoice");
        return a;
    }

    public static LocalDate paidOn(LocalDate d, LocalDate today) {
        if (d == null) return today;
        if (d.isAfter(today)) throw new BusinessLogicException("The payment date can't be in the future");
        if (d.isBefore(today.minusYears(1))) throw new BusinessLogicException("The payment date is more than a year ago");
        return d;
    }

    /**
     * Reminder stage for an unpaid invoice: 1 = due in 3 days, 2 = due today, 3 = 7 days late, 4 = 14 days late,
     * 5 = 30 days late (head office should decide whether to suspend). 0 = nothing to send yet.
     */
    public static int reminderStage(LocalDate dueOn, LocalDate today) {
        long late = ChronoUnit.DAYS.between(dueOn, today);
        if (late >= 30) return 5;
        if (late >= 14) return 4;
        if (late >= 7) return 3;
        if (late >= 0) return 2;
        if (late >= -3) return 1;
        return 0;
    }

    public static String reminderText(int stage, String number, BigDecimal due, LocalDate dueOn) {
        String amt = "₹" + due.toPlainString();
        return switch (stage) {
            case 1 -> "Invoice " + number + " for " + amt + " is due on " + dueOn + ".";
            case 2 -> "Invoice " + number + " for " + amt + " is due today.";
            case 3 -> "Invoice " + number + " (" + amt + ") is a week overdue. Please pay and share the transaction number with head office.";
            case 4 -> "Invoice " + number + " (" + amt + ") is two weeks overdue.";
            default -> "Invoice " + number + " (" + amt + ") is 30 days overdue. Head office may put the branch on hold.";
        };
    }

    public static int trialDays(Integer d) {
        if (d == null) return 0;
        if (d < 0 || d > 90) throw new BusinessLogicException("A trial can be up to 90 days");
        return d;
    }

    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }
}
