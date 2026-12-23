package com.mgps.billing;

import com.mgps.billing.BillingRules.Cycle;
import com.mgps.billing.entity.BillingInvoice;
import com.mgps.billing.entity.BillingPayment;
import com.mgps.billing.entity.BranchSubscription;
import com.mgps.billing.repository.BillingInvoiceRepository;
import com.mgps.billing.repository.BillingPaymentRepository;
import com.mgps.billing.repository.BranchSubscriptionRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SubscriptionPlan;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.repository.SubscriptionPlanRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Franchise billing (#39). Everything lives in the master database. Head office issues invoices to branches
 * (automatically before each period, or by hand) and records the payments it receives with their transaction
 * numbers; there is no payment gateway.
 */
@Service
public class BillingService {
    private static final Logger log = LoggerFactory.getLogger(BillingService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    /** Branches that existed before billing went live: their current period was settled outside the app. */
    static final LocalDate BILLING_LIVE = LocalDate.of(2026, 12, 23);
    public static final String CATEGORY = "BILLING";

    private final BranchSubscriptionRepository subs;
    private final BillingInvoiceRepository invoices;
    private final BillingPaymentRepository payments;
    private final SchoolRepository schools;
    private final SubscriptionPlanRepository plans;
    private final TenantExecutionService tenants;
    private final HeadOfficeAccess access;
    private final AppUserRepository users;
    private final JdbcTemplate jdbc;

    @Autowired(required = false) private NotificationService notifications;
    @Autowired(required = false) private com.mgps.mail.MailService mail;
    @Autowired(required = false) private com.mgps.audit.ActivityLogService activityLog;

    @Value("${billing.home-state-code:09}") private String homeCode;
    @Value("${billing.home-state:Uttar Pradesh}") private String homeState;
    @Value("${billing.seller-name:Mother's Goose Play School - Head office}") private String sellerName;
    @Value("${billing.seller-gstin:}") private String sellerGstin;
    @Value("${billing.seller-address:}") private String sellerAddress;
    @Value("${billing.sac:}") private String sac;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.headoffice.settings.HoSettingsService hoSettings;

    private String setting(String key) {
        return hoSettings == null ? null : hoSettings.get(key);
    }

    private static String firstSet(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return b == null || b.isBlank() ? null : b;
    }

    public BillingService(BranchSubscriptionRepository subs, BillingInvoiceRepository invoices, BillingPaymentRepository payments,
                          SchoolRepository schools, SubscriptionPlanRepository plans, TenantExecutionService tenants,
                          HeadOfficeAccess access, AppUserRepository users, JdbcTemplate jdbc) {
        this.subs = subs;
        this.invoices = invoices;
        this.payments = payments;
        this.schools = schools;
        this.plans = plans;
        this.tenants = tenants;
        this.access = access;
        this.users = users;
        this.jdbc = jdbc;
    }

    static LocalDate today() { return LocalDate.now(IST); }
    private static LocalDateTime now() { return LocalDateTime.now(IST); }

    // ------------------------------------------------------------------ set-up, renewals, reminders

    /** Every branch gets a subscription row; existing ones start from the current month, already settled. */
    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        try {
            int n = tenants.inMaster(() -> {
                int made = 0;
                for (School s : schools.findAllWithSubscriptionPlan()) {
                    if (subs.findBySchoolId(s.getId()).isEmpty()) { subs.save(newSubscription(s, today())); made++; }
                }
                return made;
            });
            if (n > 0) log.info("Billing: set up subscriptions for {} branches", n);
        } catch (RuntimeException ex) {
            log.warn("Billing backfill failed: {}", ex.getMessage());
        }
    }

    private BranchSubscription newSubscription(School s, LocalDate today) {
        SubscriptionPlan plan = s.getSubscriptionPlan();
        BranchSubscription b = new BranchSubscription();
        b.setId(UUID.randomUUID());
        b.setSchoolId(s.getId());
        Cycle cycle = Cycle.of(plan == null ? null : plan.getBillingCycle());
        b.setCycle(cycle.name());
        LocalDate created = s.getCreatedAt() == null ? today : s.getCreatedAt().toLocalDate();
        int trial = plan == null || plan.getTrialDays() == null ? 0 : plan.getTrialDays();
        if (created.isBefore(BILLING_LIVE)) {
            LocalDate start = today.withDayOfMonth(1);
            b.setStatus("ACTIVE");
            b.setCurrentPeriodStart(start);
            b.setCurrentPeriodEnd(BillingRules.periodEnd(start, cycle));
            b.setInvoicedThrough(b.getCurrentPeriodEnd());
        } else if (trial > 0) {
            b.setStatus("TRIAL");
            b.setTrialEndsOn(created.plusDays(trial - 1L));
        } else {
            b.setStatus("ACTIVE");
            b.setCurrentPeriodStart(created);
            b.setCurrentPeriodEnd(BillingRules.periodEnd(created, cycle));
            b.setInvoicedThrough(created.minusDays(1));
        }
        b.setCreatedAt(now());
        b.setUpdatedAt(now());
        return b;
    }

    /** Called when a branch is created, so its trial or first invoice starts straight away. */
    public void onBranchCreated(UUID schoolId) {
        try {
            tenants.inMaster(() -> {
                School s = schools.findByIdWithSubscriptionPlan(schoolId).orElseThrow();
                BranchSubscription b = subs.findBySchoolId(schoolId).orElseGet(() -> subs.save(newSubscription(s, today())));
                advance(b, s, today(), "Head office");
            });
        } catch (RuntimeException ex) {
            log.warn("Billing set-up for new branch {} failed: {}", schoolId, ex.getMessage());
        }
    }

    /** Daily: trials that ended, periods that rolled over, renewal invoices due, reminders for unpaid ones. */
    public Map<String, Integer> runDaily(LocalDate today) {
        return tenants.inMaster(() -> {
            int issued = 0, reminded = 0;
            for (School s : schools.findAllWithSubscriptionPlan()) {
                BranchSubscription b = subs.findBySchoolId(s.getId()).orElseGet(() -> subs.save(newSubscription(s, today)));
                issued += advance(b, s, today, "Automatic renewal");
            }
            for (BillingInvoice inv : invoices.findByStatusIn(List.of("DUE", "PARTIAL"))) {
                int stage = BillingRules.reminderStage(inv.getDueOn(), today);
                if (stage > inv.getReminderStage()) {
                    tellBranch(inv.getSchoolId(), stage >= 3 ? "Franchise invoice overdue" : "Franchise invoice due",
                        BillingRules.reminderText(stage, inv.getNumber(), inv.outstanding(), inv.getDueOn()));
                    inv.setReminderStage(stage);
                    invoices.save(inv);
                    reminded++;
                }
            }
            return Map.of("issued", issued, "reminded", reminded);
        });
    }

    /** Moves one branch forward to {@code today}; returns how many invoices it issued. */
    private int advance(BranchSubscription b, School s, LocalDate today, String by) {
        if ("CANCELLED".equals(b.getStatus())) return 0;
        Cycle cycle = Cycle.of(b.getCycle());
        if ("TRIAL".equals(b.getStatus())) {
            if (b.getTrialEndsOn() == null || !today.isAfter(b.getTrialEndsOn())) return 0;
            LocalDate start = b.getTrialEndsOn().plusDays(1);
            b.setStatus("ACTIVE");
            b.setCurrentPeriodStart(start);
            b.setCurrentPeriodEnd(BillingRules.periodEnd(start, cycle));
            b.setInvoicedThrough(start.minusDays(1));
        }
        for (int i = 0; i < 24 && today.isAfter(b.getCurrentPeriodEnd()); i++) {
            LocalDate start = b.getCurrentPeriodEnd().plusDays(1);
            b.setCurrentPeriodStart(start);
            b.setCurrentPeriodEnd(BillingRules.periodEnd(start, cycle));
        }
        int issued = 0;
        for (int i = 0; i < 3; i++) {
            LocalDate next = b.getInvoicedThrough().plusDays(1);
            if (today.isBefore(next.minusDays(BillingRules.RENEW_DAYS_AHEAD))) break;
            if (issue(b, s, next, today, by) != null) issued++;
        }
        b.setUpdatedAt(now());
        subs.save(b);
        return issued;
    }

    /** Issues the invoice for the period starting {@code start}. Free plans move the date on without an invoice. */
    private synchronized BillingInvoice issue(BranchSubscription b, School s, LocalDate start, LocalDate today, String by) {
        Cycle cycle = Cycle.of(b.getCycle());
        LocalDate end = BillingRules.periodEnd(start, cycle);
        SubscriptionPlan plan = s.getSubscriptionPlan();
        b.setInvoicedThrough(end);
        if (plan == null || plan.getMonthlyPrice() == null || plan.getMonthlyPrice().signum() == 0) return null;
        if (invoices.existsBySchoolIdAndPeriodStartAndStatusNot(s.getId(), start, "VOID")) return null;
        BigDecimal rate = plan.getGstRate() == null ? BillingRules.DEFAULT_GST : plan.getGstRate();
        BillingRules.Tax tax = BillingRules.tax(BillingRules.amountFor(plan.getMonthlyPrice(), cycle), rate,
            BillingRules.intraState(s.getGstin(), s.getState(), homeCode, homeState));
        String prefix = "MGPS/" + BillingRules.financialYear(today) + "/";
        BillingInvoice inv = new BillingInvoice();
        inv.setId(UUID.randomUUID());
        inv.setNumber(BillingRules.invoiceNumber(today, (int) invoices.countByPrefix(prefix) + 1));
        inv.setSchoolId(s.getId());
        inv.setSchoolName(s.getName());
        inv.setSchoolGstin(s.getGstin());
        inv.setSchoolAddress(String.join(", ", java.util.stream.Stream.of(s.getAddress(), s.getCity(), s.getState(), s.getPostalCode())
            .filter(x -> x != null && !x.isBlank()).toList()));
        inv.setPlanName(plan.getPlanName());
        inv.setCycle(cycle.name());
        inv.setPeriodStart(start);
        inv.setPeriodEnd(end);
        inv.setIssuedOn(today);
        inv.setDueOn(BillingRules.dueOn(today, start));
        inv.setTaxable(tax.taxable());
        inv.setGstRate(tax.rate());
        inv.setCgst(tax.cgst());
        inv.setSgst(tax.sgst());
        inv.setIgst(tax.igst());
        inv.setTotal(tax.total());
        inv.setPaid(BigDecimal.ZERO.setScale(2));
        inv.setStatus("DUE");
        inv.setCreatedBy(by);
        inv.setCreatedAt(now());
        invoices.save(inv);
        tellBranch(s.getId(), "New franchise invoice",
            "Invoice " + inv.getNumber() + " for ₹" + inv.getTotal().toPlainString() + " (" + start + " to " + end + ") is due on " + inv.getDueOn() + ".");
        audit(s.getId(), "BILLING_INVOICE_ISSUED", inv.getId(), Map.of("number", inv.getNumber(), "total", inv.getTotal().toPlainString()));
        return inv;
    }

    // ------------------------------------------------------------------ head-office actions

    public Map<String, Object> changeSubscription(UUID schoolId, String planId, String cycle, String status, LocalDate trialEndsOn, String notes) {
        assertVisible(schoolId);
        tenants.inMaster(() -> {
            School s = schools.findByIdWithSubscriptionPlan(schoolId).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
            BranchSubscription b = subs.findBySchoolId(schoolId).orElseGet(() -> subs.save(newSubscription(s, today())));
            Map<String, Object> changed = new LinkedHashMap<>();
            if (planId != null && !planId.isBlank()) {
                SubscriptionPlan p = plans.findById(UUID.fromString(planId)).orElseThrow(() -> new ResourceNotFoundException("Plan not found"));
                if (!Boolean.TRUE.equals(p.getIsActive())) throw new BusinessLogicException(p.getPlanName() + " is retired; choose a current plan");
                if (s.getSubscriptionPlan() == null || !s.getSubscriptionPlan().getId().equals(p.getId())) {
                    changed.put("plan", p.getPlanName());
                    s.setSubscriptionPlan(p);
                    schools.save(s);
                }
            }
            if (cycle != null && !cycle.isBlank() && !Cycle.of(cycle).name().equals(b.getCycle())) {
                b.setCycle(Cycle.of(cycle).name());
                changed.put("cycle", b.getCycle());
            }
            if (status != null && !status.isBlank() && !status.equals(b.getStatus())) {
                LocalDate t = today();
                switch (status) {
                    case "CANCELLED" -> b.setStatus("CANCELLED");
                    case "TRIAL" -> {
                        if (trialEndsOn == null || trialEndsOn.isBefore(t) || trialEndsOn.isAfter(t.plusDays(90)))
                            throw new BusinessLogicException("Choose when the trial ends (within the next 90 days)");
                        b.setStatus("TRIAL");
                        b.setTrialEndsOn(trialEndsOn);
                    }
                    case "ACTIVE" -> {
                        b.setStatus("ACTIVE");
                        if (b.getCurrentPeriodEnd() == null || t.isAfter(b.getCurrentPeriodEnd()) || b.getInvoicedThrough() == null) {
                            b.setCurrentPeriodStart(t);
                            b.setCurrentPeriodEnd(BillingRules.periodEnd(t, Cycle.of(b.getCycle())));
                            b.setInvoicedThrough(t.minusDays(1));
                        }
                    }
                    default -> throw new BusinessLogicException("Status should be trial, active or cancelled");
                }
                changed.put("status", b.getStatus());
            } else if ("TRIAL".equals(b.getStatus()) && trialEndsOn != null && !trialEndsOn.equals(b.getTrialEndsOn())) {
                if (trialEndsOn.isBefore(today()) || trialEndsOn.isAfter(today().plusDays(90))) throw new BusinessLogicException("Choose when the trial ends (within the next 90 days)");
                b.setTrialEndsOn(trialEndsOn);
                changed.put("trialEndsOn", trialEndsOn.toString());
            }
            if (notes != null) b.setNotes(notes.isBlank() ? null : notes.trim().length() > 300 ? notes.trim().substring(0, 300) : notes.trim());
            b.setUpdatedAt(now());
            subs.save(b);
            if (!changed.isEmpty()) audit(schoolId, "BILLING_SUBSCRIPTION_CHANGED", b.getId(), changed);
            advance(b, s, today(), callerName());
        });
        // Read back after the change has committed.
        return branchDetail(schoolId);
    }

    /** Head office issues the next period's invoice now instead of waiting for the renewal date. */
    public Map<String, Object> issueNext(UUID schoolId) {
        assertVisible(schoolId);
        return tenants.inMaster(() -> {
            School s = schools.findByIdWithSubscriptionPlan(schoolId).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
            BranchSubscription b = subs.findBySchoolId(schoolId).orElseGet(() -> subs.save(newSubscription(s, today())));
            if ("CANCELLED".equals(b.getStatus())) throw new BusinessLogicException("The subscription is cancelled; reactivate it first");
            if ("TRIAL".equals(b.getStatus())) throw new BusinessLogicException("The branch is on a free trial until " + b.getTrialEndsOn() + "; end the trial first");
            SubscriptionPlan plan = s.getSubscriptionPlan();
            if (plan == null || plan.getMonthlyPrice() == null || plan.getMonthlyPrice().signum() == 0)
                throw new BusinessLogicException("The branch is on a free plan, so there is nothing to invoice");
            BillingInvoice inv = issue(b, s, b.getInvoicedThrough().plusDays(1), today(), callerName());
            if (inv == null) throw new BusinessLogicException("That period has already been invoiced");
            b.setUpdatedAt(now());
            subs.save(b);
            return invoiceView(inv);
        });
    }

    public Map<String, Object> recordPayment(UUID invoiceId, BigDecimal amount, LocalDate paidOn, String method, String reference, String note) {
        return tenants.inMaster(() -> {
            BillingInvoice inv = invoices.findById(invoiceId).orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
            assertVisible(inv.getSchoolId());
            if ("VOID".equals(inv.getStatus())) throw new BusinessLogicException("This invoice was cancelled");
            if ("PAID".equals(inv.getStatus())) throw new BusinessLogicException("This invoice is already paid in full");
            String m = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
            String ref = BillingRules.reference(m, reference);
            if (ref != null && payments.existsByMethodAndReference(m, ref)) throw new BusinessLogicException("A payment with transaction number " + ref + " is already recorded");
            BigDecimal a = BillingRules.paymentAmount(amount, inv.outstanding());
            BillingPayment p = new BillingPayment();
            p.setId(UUID.randomUUID());
            p.setInvoiceId(inv.getId());
            p.setSchoolId(inv.getSchoolId());
            p.setAmount(a);
            p.setPaidOn(BillingRules.paidOn(paidOn, today()));
            p.setMethod(m);
            p.setReference(ref);
            p.setNote(note == null || note.isBlank() ? null : note.trim().length() > 300 ? note.trim().substring(0, 300) : note.trim());
            p.setRecordedBy(callerName());
            p.setCreatedAt(now());
            payments.save(p);
            inv.setPaid(BillingRules.money(inv.getPaid().add(a)));
            inv.setStatus(inv.outstanding().signum() == 0 ? "PAID" : "PARTIAL");
            invoices.save(inv);
            tellBranch(inv.getSchoolId(), "Payment received",
                "Head office received ₹" + a.toPlainString() + " for invoice " + inv.getNumber() + (ref == null ? "" : " (ref " + ref + ")")
                    + (inv.outstanding().signum() == 0 ? ". It is now paid in full." : ". ₹" + inv.outstanding().toPlainString() + " is still due."));
            audit(inv.getSchoolId(), "BILLING_PAYMENT_RECORDED", inv.getId(), Map.of("number", inv.getNumber(), "amount", a.toPlainString(), "method", m));
            return invoiceView(inv);
        });
    }

    public Map<String, Object> voidInvoice(UUID invoiceId, String reason) {
        return tenants.inMaster(() -> {
            BillingInvoice inv = invoices.findById(invoiceId).orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
            assertVisible(inv.getSchoolId());
            if ("VOID".equals(inv.getStatus())) throw new BusinessLogicException("This invoice is already cancelled");
            if (inv.getPaid().signum() > 0) throw new BusinessLogicException("Payments are recorded against this invoice, so it can't be cancelled");
            String r = reason == null ? "" : reason.trim();
            if (r.length() < 5) throw new BusinessLogicException("Say why the invoice is being cancelled");
            inv.setStatus("VOID");
            inv.setVoidReason(r.length() > 300 ? r.substring(0, 300) : r);
            invoices.save(inv);
            subs.findBySchoolId(inv.getSchoolId()).ifPresent(b -> {
                if (inv.getPeriodEnd().equals(b.getInvoicedThrough())) {
                    b.setInvoicedThrough(inv.getPeriodStart().minusDays(1));
                    b.setUpdatedAt(now());
                    subs.save(b);
                }
            });
            audit(inv.getSchoolId(), "BILLING_INVOICE_VOIDED", inv.getId(), Map.of("number", inv.getNumber(), "reason", inv.getVoidReason()));
            return invoiceView(inv);
        });
    }

    // ------------------------------------------------------------------ reads

    public Map<String, Object> overview() {
        return tenants.inMaster(() -> {
            LocalDate t = today();
            List<School> list = visible(schools.findAllWithSubscriptionPlan());
            Map<UUID, List<BillingInvoice>> bySchool = invoices.findAllByOrderByIssuedOnDescNumberDesc().stream()
                .collect(Collectors.groupingBy(BillingInvoice::getSchoolId));
            List<Map<String, Object>> rows = new ArrayList<>();
            BigDecimal mrr = BigDecimal.ZERO, outstanding = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
            int overdueBranches = 0, trialsEnding = 0, renewals = 0, overLimit = 0;
            for (School s : list) {
                Map<String, Object> row = branchRow(s, bySchool.getOrDefault(s.getId(), List.of()), t);
                rows.add(row);
                @SuppressWarnings("unchecked") Map<String, Object> sub = (Map<String, Object>) row.get("subscription");
                String ds = (String) sub.get("displayStatus");
                if (("ACTIVE".equals(ds) || "OVERDUE".equals(ds)) && s.getSubscriptionPlan() != null && s.getSubscriptionPlan().getMonthlyPrice() != null)
                    mrr = mrr.add(s.getSubscriptionPlan().getMonthlyPrice());
                outstanding = outstanding.add((BigDecimal) row.get("outstanding"));
                overdue = overdue.add((BigDecimal) row.get("overdue"));
                if (((BigDecimal) row.get("overdue")).signum() > 0) overdueBranches++;
                if ("TRIAL".equals(ds) && sub.get("trialEndsOn") != null && !((LocalDate) sub.get("trialEndsOn")).isAfter(t.plusDays(14))) trialsEnding++;
                if (sub.get("nextInvoiceOn") != null && !((LocalDate) sub.get("nextInvoiceOn")).isAfter(t.plusDays(30))) renewals++;
                if (Boolean.TRUE.equals(((Map<?, ?>) row.get("usage")).get("overLimit"))) overLimit++;
            }
            Set<UUID> ids = list.stream().map(School::getId).collect(Collectors.toSet());
            BigDecimal collected = payments.findAllByOrderByPaidOnDescCreatedAtDesc().stream()
                .filter(p -> ids.contains(p.getSchoolId()) && p.getPaidOn().getYear() == t.getYear() && p.getPaidOn().getMonth() == t.getMonth())
                .map(BillingPayment::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            Map<String, Object> kpis = new LinkedHashMap<>();
            kpis.put("monthlyRecurring", BillingRules.money(mrr));
            kpis.put("outstanding", BillingRules.money(outstanding));
            kpis.put("overdue", BillingRules.money(overdue));
            kpis.put("overdueBranches", overdueBranches);
            kpis.put("collectedThisMonth", BillingRules.money(collected));
            kpis.put("trialsEndingSoon", trialsEnding);
            kpis.put("renewalsNext30Days", renewals);
            kpis.put("overLimitBranches", overLimit);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("today", t);
            out.put("kpis", kpis);
            out.put("branches", rows);
            out.put("canManage", canManage());
            return out;
        });
    }

    public Map<String, Object> branchDetail(UUID schoolId) {
        assertVisible(schoolId);
        return tenants.inMaster(() -> {
            School s = schools.findByIdWithSubscriptionPlan(schoolId).orElseThrow(() -> new ResourceNotFoundException("Branch not found"));
            List<BillingInvoice> inv = invoices.findBySchoolIdOrderByIssuedOnDescNumberDesc(schoolId);
            Map<String, Object> out = branchRow(s, inv, today());
            out.put("invoices", inv.stream().map(this::invoiceSummary).toList());
            out.put("payments", payments.findBySchoolIdOrderByPaidOnDescCreatedAtDesc(schoolId).stream().map(p -> paymentView(p, inv)).toList());
            out.put("canManage", canManage());
            return out;
        });
    }

    public List<Map<String, Object>> invoiceList(String status, UUID schoolId) {
        return tenants.inMaster(() -> {
            Set<UUID> ids = visible(schools.findAll()).stream().map(School::getId).collect(Collectors.toSet());
            return invoices.findAllByOrderByIssuedOnDescNumberDesc().stream()
                .filter(i -> ids.contains(i.getSchoolId()))
                .filter(i -> schoolId == null || schoolId.equals(i.getSchoolId()))
                .map(this::invoiceSummary)
                .filter(m -> status == null || status.isBlank() || status.equalsIgnoreCase((String) m.get("displayStatus"))
                    || ("UNPAID".equalsIgnoreCase(status) && List.of("DUE", "PARTIAL", "OVERDUE").contains(m.get("displayStatus"))))
                .toList();
        });
    }

    public Map<String, Object> invoice(UUID id) {
        return tenants.inMaster(() -> {
            BillingInvoice inv = invoices.findById(id).orElseThrow(() -> new ResourceNotFoundException("Invoice not found"));
            assertVisible(inv.getSchoolId());
            return invoiceView(inv);
        });
    }

    private Map<String, Object> branchRow(School s, List<BillingInvoice> inv, LocalDate t) {
        BranchSubscription b = subs.findBySchoolId(s.getId()).orElse(null);
        SubscriptionPlan plan = s.getSubscriptionPlan();
        BigDecimal outstanding = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
        LocalDate oldestDue = null;
        int stage = 0;
        for (BillingInvoice i : inv) {
            if (!List.of("DUE", "PARTIAL").contains(i.getStatus())) continue;
            outstanding = outstanding.add(i.outstanding());
            if (t.isAfter(i.getDueOn())) {
                overdue = overdue.add(i.outstanding());
                if (oldestDue == null || i.getDueOn().isBefore(oldestDue)) oldestDue = i.getDueOn();
            }
            stage = Math.max(stage, BillingRules.reminderStage(i.getDueOn(), t));
        }
        Map<String, Object> sub = new LinkedHashMap<>();
        if (b == null) {
            sub.put("displayStatus", "NOT_SET_UP");
        } else {
            String ds = "CANCELLED".equals(b.getStatus()) ? "CANCELLED" : "TRIAL".equals(b.getStatus()) ? "TRIAL" : overdue.signum() > 0 ? "OVERDUE" : "ACTIVE";
            Cycle c = Cycle.of(b.getCycle());
            sub.put("id", b.getId());
            sub.put("status", b.getStatus());
            sub.put("displayStatus", ds);
            sub.put("cycle", c.name());
            sub.put("cycleLabel", c.label);
            sub.put("trialEndsOn", b.getTrialEndsOn());
            sub.put("currentPeriodStart", b.getCurrentPeriodStart());
            sub.put("currentPeriodEnd", b.getCurrentPeriodEnd());
            sub.put("invoicedThrough", b.getInvoicedThrough());
            sub.put("notes", b.getNotes());
            boolean free = plan == null || plan.getMonthlyPrice() == null || plan.getMonthlyPrice().signum() == 0;
            if (!"CANCELLED".equals(b.getStatus()) && !free) {
                LocalDate nextStart = "TRIAL".equals(b.getStatus()) ? (b.getTrialEndsOn() == null ? null : b.getTrialEndsOn().plusDays(1))
                    : b.getInvoicedThrough() == null ? null : b.getInvoicedThrough().plusDays(1);
                if (nextStart != null) {
                    LocalDate on = nextStart.minusDays(BillingRules.RENEW_DAYS_AHEAD);
                    sub.put("nextInvoiceOn", "TRIAL".equals(b.getStatus()) ? nextStart : on.isBefore(t) ? t : on);
                    sub.put("nextPeriodStart", nextStart);
                    BillingRules.Tax tax = BillingRules.tax(BillingRules.amountFor(plan.getMonthlyPrice(), c),
                        plan.getGstRate() == null ? BillingRules.DEFAULT_GST : plan.getGstRate(),
                        BillingRules.intraState(s.getGstin(), s.getState(), homeCode, homeState));
                    sub.put("nextAmount", tax.total());
                }
            }
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("schoolId", s.getId());
        row.put("name", s.getName());
        row.put("code", s.getCode());
        row.put("city", s.getCity());
        row.put("branchStatus", s.getStatus());
        row.put("gstin", s.getGstin());
        Map<String, Object> p = new LinkedHashMap<>();
        if (plan != null) {
            p.put("planId", plan.getId());
            p.put("planName", plan.getPlanName());
            p.put("monthlyPrice", BillingRules.money(plan.getMonthlyPrice()));
            p.put("gstRate", plan.getGstRate() == null ? BillingRules.DEFAULT_GST : plan.getGstRate());
        }
        row.put("plan", p);
        row.put("subscription", sub);
        row.put("usage", usage(s, plan));
        row.put("outstanding", BillingRules.money(outstanding));
        row.put("overdue", BillingRules.money(overdue));
        row.put("daysOverdue", oldestDue == null ? 0 : ChronoUnit.DAYS.between(oldestDue, t));
        row.put("reminderStage", stage);
        row.put("suggestHold", stage >= 5);
        return row;
    }

    /** Children, staff and app users at the branch against the plan's limits. */
    private Map<String, Object> usage(School s, SubscriptionPlan plan) {
        Map<String, Object> u = new LinkedHashMap<>();
        try {
            long[] n = tenants.inTenant(s, () -> new long[]{
                count("SELECT COUNT(*) FROM students WHERE status IN ('ADMITTED','ACTIVE')"),
                count("SELECT COUNT(*) FROM staff_members WHERE status <> 'INACTIVE'"),
                count("SELECT COUNT(*) FROM app_users WHERE status = 'ACTIVE'")});
            u.put("students", n[0]);
            u.put("staff", n[1]);
            u.put("users", n[2]);
        } catch (RuntimeException ex) {
            log.debug("Usage for {} unavailable: {}", s.getId(), ex.getMessage());
            u.put("unavailable", true);
        }
        if (plan != null) {
            u.put("maxStudents", plan.getMaxStudents());
            u.put("maxStaff", plan.getMaxStaff());
            u.put("maxUsers", plan.getMaxUsers());
            boolean over = over(u.get("students"), plan.getMaxStudents()) || over(u.get("staff"), plan.getMaxStaff()) || over(u.get("users"), plan.getMaxUsers());
            u.put("overLimit", over);
        }
        return u;
    }

    private static boolean over(Object used, Integer max) {
        return used instanceof Long l && max != null && l > max;
    }

    private long count(String sql) {
        Long v = jdbc.queryForObject(sql, Long.class);
        return v == null ? 0 : v;
    }

    private Map<String, Object> invoiceSummary(BillingInvoice i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.getId());
        m.put("number", i.getNumber());
        m.put("schoolId", i.getSchoolId());
        m.put("schoolName", i.getSchoolName());
        m.put("planName", i.getPlanName());
        m.put("cycle", i.getCycle());
        m.put("periodStart", i.getPeriodStart());
        m.put("periodEnd", i.getPeriodEnd());
        m.put("issuedOn", i.getIssuedOn());
        m.put("dueOn", i.getDueOn());
        m.put("taxable", i.getTaxable());
        m.put("total", i.getTotal());
        m.put("paid", i.getPaid());
        m.put("outstanding", BillingRules.money(i.outstanding()));
        m.put("status", i.getStatus());
        m.put("displayStatus", displayStatus(i));
        m.put("daysOverdue", "OVERDUE".equals(displayStatus(i)) ? ChronoUnit.DAYS.between(i.getDueOn(), today()) : 0);
        m.put("voidReason", i.getVoidReason());
        return m;
    }

    private static String displayStatus(BillingInvoice i) {
        if (List.of("DUE", "PARTIAL").contains(i.getStatus()) && today().isAfter(i.getDueOn())) return "OVERDUE";
        return i.getStatus();
    }

    private Map<String, Object> invoiceView(BillingInvoice i) {
        Map<String, Object> m = invoiceSummary(i);
        m.put("schoolGstin", i.getSchoolGstin());
        m.put("schoolAddress", i.getSchoolAddress());
        m.put("gstRate", i.getGstRate());
        m.put("cgst", i.getCgst());
        m.put("sgst", i.getSgst());
        m.put("igst", i.getIgst());
        m.put("createdBy", i.getCreatedBy());
        Map<String, Object> seller = new LinkedHashMap<>();
        // Head office settings (#45) first; the server configuration is the fallback.
        seller.put("name", firstSet(setting("organisationName"), sellerName));
        seller.put("gstin", firstSet(setting("sellerGstin"), sellerGstin));
        seller.put("address", firstSet(setting("sellerAddress"), sellerAddress));
        seller.put("sac", firstSet(setting("sac"), sac));
        m.put("seller", seller);
        List<BillingInvoice> self = List.of(i);
        m.put("payments", payments.findByInvoiceIdOrderByPaidOnAscCreatedAtAsc(i.getId()).stream().map(p -> paymentView(p, self)).toList());
        return m;
    }

    private Map<String, Object> paymentView(BillingPayment p, List<BillingInvoice> inv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("invoiceId", p.getInvoiceId());
        m.put("invoiceNumber", inv.stream().filter(i -> i.getId().equals(p.getInvoiceId())).map(BillingInvoice::getNumber).findFirst().orElse(null));
        m.put("amount", p.getAmount());
        m.put("paidOn", p.getPaidOn());
        m.put("method", p.getMethod());
        m.put("methodLabel", BillingRules.METHODS.getOrDefault(p.getMethod(), p.getMethod()));
        m.put("reference", p.getReference());
        m.put("note", p.getNote());
        m.put("recordedBy", p.getRecordedBy());
        return m;
    }

    // ------------------------------------------------------------------ helpers

    private List<School> visible(List<School> all) {
        Optional<Set<UUID>> v = access.visibleSchools();
        return all.stream().filter(s -> v.map(set -> set.contains(s.getId())).orElse(true))
            .sorted(Comparator.comparing(School::getName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private void assertVisible(UUID schoolId) {
        if (!tenants.inMaster(() -> access.canSee(schoolId))) throw new ResourceNotFoundException("Branch not found");
    }

    private boolean canManage() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser u
            && (u.hasRole(UserRole.SUPER_ADMIN) || u.hasRole(UserRole.HO_FINANCE));
    }

    private String callerName() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser u)) return "Head office";
        return users.findById(u.getUserId())
            .map(a -> ((a.getFirstName() == null ? "" : a.getFirstName()) + " " + (a.getLastName() == null ? "" : a.getLastName())).trim())
            .filter(n -> !n.isBlank()).orElse(u.getUsername());
    }

    /** Branch admins hear about invoices, reminders and payments in their own app. */
    private void tellBranch(UUID schoolId, String title, String body) {
        if (notifications == null) return;
        try {
            School school = schools.findById(schoolId).orElse(null);
            if (school == null) return;
            List<AppUser> admins = users.findBySchoolId(schoolId).stream()
                .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.hasRole(UserRole.SCHOOL_ADMIN)).toList();
            if (admins.isEmpty()) return;
            List<UUID> to = admins.stream().map(AppUser::getId).toList();
            tenants.inTenant(school, () -> to.forEach(u -> notifications.notify(new NotificationMessage(schoolId, u, title, body, CATEGORY, "/"))));
            // The same notice by email, so an unpaid invoice is not missed by someone who rarely signs in.
            if (mail != null && mail.enabled()) {
                admins.forEach(a -> mail.send(a.getEmail(), title + " · " + school.getName(),
                    List.of(body, "Open the portal to see the invoice and how to pay."), "Open the portal", mail.url("/")));
            }
        } catch (RuntimeException ex) {
            log.warn("Billing notice to branch {} failed: {}", schoolId, ex.getMessage());
        }
    }

    private void audit(UUID schoolId, String action, UUID entityId, Map<String, ?> details) {
        if (activityLog != null) activityLog.recordByCurrentUser(schoolId, action, "BILLING", entityId, details);
    }
}
