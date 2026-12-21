package com.mgps.fee.ledger;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.access.AccessScopeService;
import com.mgps.access.ParentStudentLink;
import com.mgps.access.ParentStudentLinkRepository;
import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.service.NotificationMessage;
import com.mgps.communication.service.NotificationService;
import com.mgps.fee.entity.FeePayment;
import com.mgps.fee.entity.FeeSettings;
import com.mgps.fee.entity.FeeStructure;
import com.mgps.fee.entity.FineType;
import com.mgps.fee.entity.StudentFee;
import com.mgps.fee.ledger.LedgerDtos.*;
import com.mgps.fee.repository.FeePaymentRepository;
import com.mgps.fee.repository.StudentFeeRepository;
import com.mgps.fee.service.FeeService;
import com.mgps.storage.FileStorageService;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Fees beyond the plan (#25): a student's ledger and instalment schedule, numbered receipts,
 * part payments, UPI payments reported by parents and verified by the office, reversals and
 * refunds, the sibling discount and the day book. Payment is the school's own UPI ID or QR;
 * there is no gateway, so every parent payment is checked by a person before it counts.
 */
@Service
@Transactional
public class FeeLedgerService {

    static final Set<UserRole> LEADS = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.SUPER_ADMIN);
    static final Set<UserRole> OFFICE = EnumSet.of(UserRole.SCHOOL_ADMIN, UserRole.PRINCIPAL, UserRole.ACCOUNTANT);
    static final Set<String> MODES = Set.of("CASH", "UPI", "ONLINE", "BANK_TRANSFER", "CHEQUE", "CARD");
    static final Set<String> REFUND_MODES = Set.of("CASH", "UPI", "BANK_TRANSFER", "CHEQUE");
    static final Pattern UPI_ID = Pattern.compile("^[A-Za-z0-9._-]{2,256}@[A-Za-z][A-Za-z0-9.-]{1,63}$");
    static final Pattern TXN_REF = Pattern.compile("^[A-Z0-9]{6,30}$");
    static final Set<String> QR_TYPES = Set.of("image/png", "image/jpeg", "image/webp");
    static final Set<String> PROOF_TYPES = Set.of("image/png", "image/jpeg", "image/webp", "application/pdf");
    static final String PRIVATE_CATEGORY = "fee-private";
    static final int MAX_OPEN_CLAIMS = 5;
    static final int CLAIM_MAX_AGE_DAYS = 60;
    static final String PARENT_LINK = "/my-child/fees";
    static final String OFFICE_LINK = "/fees/upi";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    private final FeeService fees;
    private final StudentFeeRepository studentFees;
    private final FeePaymentRepository payments;
    private final FeeReceiptRepository receipts;
    private final FeePaymentClaimRepository claims;
    private final FeeDaybookRepository daybook;
    private final StudentRepository students;
    private final AcademicClassRepository classes;
    private final AcademicYearRepository years;
    private final AppUserRepository users;
    private final ParentStudentLinkRepository parentLinks;
    private final AccessScopeService accessScope;
    private final TenantGuard tenantGuard;
    private final NotificationService notifications;
    private final ActivityLogService activityLog;

    @Autowired(required = false)
    private FileStorageService files;

    public FeeLedgerService(FeeService fees, StudentFeeRepository studentFees, FeePaymentRepository payments, FeeReceiptRepository receipts,
                            FeePaymentClaimRepository claims, FeeDaybookRepository daybook, StudentRepository students,
                            AcademicClassRepository classes, AcademicYearRepository years, AppUserRepository users,
                            ParentStudentLinkRepository parentLinks, AccessScopeService accessScope, TenantGuard tenantGuard,
                            NotificationService notifications, ActivityLogService activityLog) {
        this.fees = fees;
        this.studentFees = studentFees;
        this.payments = payments;
        this.receipts = receipts;
        this.claims = claims;
        this.daybook = daybook;
        this.students = students;
        this.classes = classes;
        this.years = years;
        this.users = users;
        this.parentLinks = parentLinks;
        this.accessScope = accessScope;
        this.tenantGuard = tenantGuard;
        this.notifications = notifications;
        this.activityLog = activityLog;
    }

    // ================================================================ ledger

    /** For the office (FEE_MANAGE): everything about one student's fees. */
    @Transactional(readOnly = true)
    public Ledger officeLedger(UUID studentId, UUID academicYearId) {
        Student s = student(studentId);
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        return ledger(s, academicYearId, false);
    }

    /** For a parent: their own child's fees, with the school's UPI details. */
    @Transactional(readOnly = true)
    public Ledger parentLedger(UUID studentId) {
        Student s = ownChild(studentId);
        return ledger(s, null, true);
    }

    private Ledger ledger(Student s, UUID academicYearId, boolean forParent) {
        List<StudentFee> lines = linesOf(s.getId(), academicYearId);
        Map<UUID, String> yearNames = years.findAllById(lines.stream().map(l -> l.getFeeStructure().getAcademicYearId()).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(AcademicYear::getId, AcademicYear::getName, (a, b) -> a));
        List<LineView> views = lines.stream().map(l -> lineView(l, yearNames.get(l.getFeeStructure().getAcademicYearId()))).toList();
        BigDecimal dueNow = sum(views, LineView::balance);
        Instalment next = views.stream().flatMap(v -> v.schedule().stream())
            .filter(i -> !"PAID".equals(i.status()) && i.dueDate() != null && !i.dueDate().isBefore(LocalDate.now()))
            .min(Comparator.comparing(Instalment::dueDate)).orElse(null);
        Totals totals = new Totals(dueNow, sum(views, LineView::paid), sum(views, LineView::discount), sum(views, LineView::fine),
            sum(views, LineView::sessionTotal), Allocation.maxPayable(allocationLines(lines)), next);
        List<ReceiptView> rs = receiptViews(receipts.findByStudentIdOrderByReceiptDateDesc(s.getId()));
        List<ClaimView> cs = claimViews(claims.findByStudentIdOrderByCreatedAtDesc(s.getId()));
        FeeSettings settings = fees.settingsOf(s.getSchoolId());
        Upi upi = forParent && settings.getUpiId() != null
            ? new Upi(settings.getUpiId(), settings.getUpiPayeeName(), settings.getUpiQrRef() != null, settings.getPaymentNote()) : null;
        String[] brand = fees.branding(s.getSchoolId());
        return new Ledger(s.getId(), name(s), s.getAdmissionNumber(), className(s.getClassId()), brand[0], brand[1], totals, views, rs, cs, upi);
    }

    private LineView lineView(StudentFee sf, String yearName) {
        boolean monthly = fees.isMonthly(sf);
        BigDecimal paid = nz(sf.getAmountPaid());
        BigDecimal discount = nz(sf.getDiscountAmount());
        BigDecimal fine = fees.fine(sf);
        List<Instalment> schedule = schedule(sf, monthly, paid.add(discount));
        return new LineView(sf.getId(), sf.getFeeStructure().getCategory().getName(), monthly ? "MONTHLY" : "ONE_TIME", sf.getAmountDue(),
            fees.fullSessionAmount(sf), fees.dueTillDate(sf).add(fine), paid, discount, sf.getDiscountReason(), fine,
            fineRule(sf.getFeeStructure()), fees.outstanding(sf), sf.getStatus() == null ? null : sf.getStatus().name(), yearName, schedule);
    }

    /** Month by month for a monthly fee (due on the plan's day of the month, else the 10th); one row for a one-time fee. */
    List<Instalment> schedule(StudentFee sf, boolean monthly, BigDecimal covered) {
        LocalDate today = LocalDate.now();
        if (!monthly) {
            BigDecimal amount = sf.getAmountDue();
            BigDecimal paid = covered.min(amount);
            return List.of(new Instalment(1, sf.getFeeStructure().getCategory().getName(), sf.getDueDate(), amount, paid,
                status(amount, paid, sf.getDueDate(), today, true)));
        }
        LocalDate start = fees.sessionStart(sf);
        if (start == null) return List.of();
        int months = fees.monthsInSession(sf);
        int day = sf.getFeeStructure().getDueDate() != null ? sf.getFeeStructure().getDueDate().getDayOfMonth() : 10;
        BigDecimal monthlyAmount = sf.getAmountDue();
        List<Instalment> out = new ArrayList<>();
        BigDecimal left = covered;
        for (int i = 0; i < months; i++) {
            YearMonth ym = YearMonth.from(start).plusMonths(i);
            LocalDate due = ym.atDay(Math.min(day, ym.lengthOfMonth()));
            BigDecimal paid = left.min(monthlyAmount).max(BigDecimal.ZERO);
            left = left.subtract(paid);
            out.add(new Instalment(i + 1, ym.format(MONTH), due, monthlyAmount, paid, status(monthlyAmount, paid, due, today, i < fees.dueThroughMonth(sf))));
        }
        return out;
    }

    static String status(BigDecimal amount, BigDecimal paid, LocalDate due, LocalDate today, boolean dueAlready) {
        if (paid.compareTo(amount) >= 0) return "PAID";
        if (due != null && due.isBefore(today)) return "OVERDUE";
        if (paid.signum() > 0) return "PART";
        return dueAlready ? "DUE" : "UPCOMING";
    }

    static String fineRule(FeeStructure fs) {
        if (fs == null || fs.getFineType() == null || fs.getFineType() == FineType.NONE) return null;
        String grace = fs.getGracePeriodDays() != null && fs.getGracePeriodDays() > 0 ? " after " + fs.getGracePeriodDays() + " days' grace" : "";
        return fs.getFineType() == FineType.FLAT
            ? "Late fee ₹" + plain(fs.getFineAmount()) + " once" + grace
            : "Late fee " + plain(fs.getFineAmount()) + "% a month on the unpaid amount" + grace;
    }

    // ================================================================ office: part payment

    /** The office receives any amount; it settles what is due, oldest first, then pays monthly fees ahead. */
    public ReceiptView collect(PayRequest req) {
        if (req == null || req.studentId() == null) throw new BusinessLogicException("Choose the student");
        Student s = student(req.studentId());
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        String mode = mode(req.paymentMode());
        String txn = trim(req.transactionId());
        if (!"CASH".equals(mode) && txn == null) throw new BusinessLogicException("Enter the transaction reference for " + mode.toLowerCase(Locale.ROOT).replace('_', ' ') + " payments");
        FeeReceipt r = allocateAndIssue(s, req.academicYearId(), money(req.amount()), mode, txn, trim(req.remarks()), FeeReceipt.OFFICE, null);
        activityLog.recordByCurrentUser(s.getSchoolId(), "FEE_COLLECTED", "FEE_RECEIPT", r.getId(), Map.of("amount", r.getTotal(), "mode", mode));
        notifyParents(s, "Fee received: ₹" + plain(r.getTotal()) + " for " + s.getFirstName(),
            "Receipt " + r.getReceiptNumber() + ". Open Fees in the app to download it.");
        return receiptViews(List.of(r)).get(0);
    }

    private FeeReceipt allocateAndIssue(Student s, UUID academicYearId, BigDecimal amount, String mode, String txn, String remarks,
                                        String source, UUID claimId) {
        List<StudentFee> lines = linesOf(s.getId(), academicYearId);
        Map<UUID, StudentFee> byId = lines.stream().collect(Collectors.toMap(StudentFee::getId, Function.identity()));
        List<Allocation.Share> shares;
        try {
            shares = Allocation.split(allocationLines(lines), amount);
        } catch (IllegalArgumentException e) {
            throw new BusinessLogicException(e.getMessage());
        }
        UUID me = accessScope.currentUserId();
        List<FeePayment> recorded = new ArrayList<>();
        for (Allocation.Share share : shares) {
            StudentFee sf = byId.get(share.lineId());
            Integer from = null, to = null;
            if (fees.isMonthly(sf) && sf.getAmountDue().signum() > 0) {
                int before = fees.paidThroughMonth(sf);
                int after = Math.min(fees.monthsInSession(sf), nz(sf.getAmountPaid()).add(nz(sf.getDiscountAmount())).add(share.amount())
                    .divide(sf.getAmountDue(), 0, RoundingMode.FLOOR).intValue());
                if (after > before) { from = before + 1; to = after; }
            }
            recorded.add(fees.recordLine(sf, share.amount(), BigDecimal.ZERO, mode, txn, remarks, me, from, to));
        }
        return fees.issueReceipt(s.getSchoolId(), s.getId(), recorded, mode, txn, remarks, source, claimId, me);
    }

    private List<Allocation.Line> allocationLines(List<StudentFee> lines) {
        return lines.stream().map(sf -> {
            BigDecimal dueNow = fees.outstanding(sf);
            BigDecimal remainingSession = fees.fullSessionAmount(sf).add(fees.fine(sf)).subtract(nz(sf.getAmountPaid())).subtract(nz(sf.getDiscountAmount()));
            BigDecimal ahead = remainingSession.subtract(dueNow).max(BigDecimal.ZERO);
            LocalDate due = sf.getDueDate() != null ? sf.getDueDate() : fees.sessionStart(sf);
            return new Allocation.Line(sf.getId(), due, sf.getFeeStructure().getCategory().getName(), dueNow, ahead);
        }).toList();
    }

    // ================================================================ office: reversal

    /** Cancels a receipt (entered by mistake) or records a refund. The amounts stop counting and the balance goes back up. */
    public ReceiptView reverse(UUID receiptId, Reverse req) {
        FeeReceipt r = receipts.findById(receiptId).orElseThrow(() -> new ResourceNotFoundException("Receipt not found"));
        tenantGuard.assertSchoolAccessible(r.getSchoolId());
        requireLead("Only the school admin or principal cancels or refunds a receipt");
        if (!r.isActive()) throw new BusinessLogicException("This receipt is already " + (r.getRefundMode() != null ? "refunded" : "cancelled"));
        String reason = trim(req == null ? null : req.reason());
        if (reason == null || reason.length() < 5) throw new BusinessLogicException("Give a reason (at least 5 characters)");
        if (reason.length() > 500) throw new BusinessLogicException("The reason is too long");
        String refund = trim(req.refundMode());
        if (refund != null) {
            refund = refund.toUpperCase(Locale.ROOT);
            if (!REFUND_MODES.contains(refund)) throw new BusinessLogicException("Choose how the money was refunded");
        }
        for (FeePayment p : payments.findByReceiptIdIn(List.of(r.getId()))) {
            if (p.isReversed()) continue;
            StudentFee sf = p.getStudentFee();
            sf.setAmountPaid(nz(sf.getAmountPaid()).subtract(p.getAmountPaid()).max(BigDecimal.ZERO));
            if (p.getDiscountGiven().signum() > 0) sf.setDiscountAmount(nz(sf.getDiscountAmount()).subtract(p.getDiscountGiven()).max(BigDecimal.ZERO));
            fees.refreshStatus(sf);
            studentFees.save(sf);
            p.setReversed(true);
            payments.save(p);
        }
        r.reverse(accessScope.currentUserId(), reason, refund);
        receipts.save(r);
        Student s = student(r.getStudentId());
        activityLog.recordByCurrentUser(r.getSchoolId(), refund != null ? "FEE_REFUNDED" : "FEE_RECEIPT_CANCELLED", "FEE_RECEIPT", r.getId(),
            Map.of("receipt", r.getReceiptNumber(), "amount", r.getTotal(), "reason", reason));
        notifyParents(s, (refund != null ? "Refund: receipt " : "Receipt cancelled: ") + r.getReceiptNumber(),
            "₹" + plain(r.getTotal()) + (refund != null ? " refunded by " + refund.toLowerCase(Locale.ROOT).replace('_', ' ') : " no longer counts") + ". Reason: " + reason);
        return receiptViews(List.of(r)).get(0);
    }

    // ================================================================ parent: report a UPI payment

    public ClaimView submitClaim(UUID studentId, ClaimRequest req) {
        Student s = ownChild(studentId);
        FeeSettings settings = fees.settingsOf(s.getSchoolId());
        if (settings.getUpiId() == null && settings.getUpiQrRef() == null) {
            throw new BusinessLogicException("The school hasn't set up UPI payments yet. Please pay at the office.");
        }
        if (req == null) throw new BusinessLogicException("Fill in the payment details");
        BigDecimal amount = money(req.amount());
        BigDecimal max = Allocation.maxPayable(allocationLines(linesOf(s.getId(), null)));
        if (amount.compareTo(max) > 0) throw new BusinessLogicException("That is more than is left to pay (₹" + plain(max) + "). Check the amount.");
        String ref = normaliseRef(req.transactionRef());
        LocalDate paidOn = req.paidOn() == null ? LocalDate.now() : req.paidOn();
        if (paidOn.isAfter(LocalDate.now())) throw new BusinessLogicException("The payment date can't be in the future");
        if (paidOn.isBefore(LocalDate.now().minusDays(CLAIM_MAX_AGE_DAYS))) throw new BusinessLogicException("For payments older than " + CLAIM_MAX_AGE_DAYS + " days, please contact the office");
        if (claims.existsBySchoolIdAndTransactionRefIgnoreCaseAndStatusNot(s.getSchoolId(), ref, FeePaymentClaim.REJECTED)
            || receipts.existsBySchoolIdAndStatusAndTransactionIdIgnoreCase(s.getSchoolId(), FeeReceipt.ACTIVE, ref)) {
            throw new BusinessLogicException("This transaction number has already been reported. If it's for another child, call the office.");
        }
        if (claims.countByStudentIdAndStatus(s.getId(), FeePaymentClaim.SUBMITTED) >= MAX_OPEN_CLAIMS) {
            throw new BusinessLogicException("You have " + MAX_OPEN_CLAIMS + " payments waiting to be checked. The office will confirm them soon.");
        }
        String note = trim(req.note());
        if (note != null && note.length() > 500) throw new BusinessLogicException("The note is too long");
        String proof = null;
        if (req.proof() != null && req.proof().dataUrl() != null && !req.proof().dataUrl().isBlank()) {
            proof = store(s.getSchoolId(), req.proof().dataUrl(), PROOF_TYPES, "Attach a screenshot (JPG, PNG) or a PDF");
        }
        FeePaymentClaim c;
        try {
            c = claims.saveAndFlush(new FeePaymentClaim(s.getSchoolId(), s.getId(), accessScope.currentUserId(), amount, ref, paidOn, note, proof));
        } catch (DataIntegrityViolationException e) {
            throw new BusinessLogicException("This transaction number has already been reported.");
        }
        String parent = nameOfUser(c.getParentUserId());
        for (UUID staff : office(s.getSchoolId())) {
            notifications.notify(new NotificationMessage(s.getSchoolId(), staff, "UPI payment to check: ₹" + plain(amount) + " for " + name(s),
                parent + " paid on " + paidOn + ", reference " + ref + ". Match it in the bank statement, then verify it in Fees.", "FEES", OFFICE_LINK));
        }
        activityLog.recordByCurrentUser(s.getSchoolId(), "FEE_UPI_REPORTED", "FEE_CLAIM", c.getId(), Map.of("amount", amount, "ref", ref));
        return claimViews(List.of(c)).get(0);
    }

    // ================================================================ office: check UPI payments

    @Transactional(readOnly = true)
    public List<ClaimView> claimsFor(UUID schoolId, String status) {
        tenantGuard.assertSchoolAccessible(schoolId);
        List<FeePaymentClaim> list = "done".equalsIgnoreCase(status)
            ? claims.findTop100BySchoolIdAndStatusNotOrderByReviewedAtDesc(schoolId, FeePaymentClaim.SUBMITTED)
            : claims.findBySchoolIdAndStatusOrderByCreatedAtAsc(schoolId, FeePaymentClaim.SUBMITTED);
        return claimViews(list);
    }

    @Transactional(readOnly = true)
    public long pendingClaims(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return claims.countBySchoolIdAndStatus(schoolId, FeePaymentClaim.SUBMITTED);
    }

    /** The money is in the bank: issue the receipt. The amount can be corrected to what actually arrived. */
    public ClaimView verify(UUID claimId, Review review) {
        FeePaymentClaim c = openClaim(claimId);
        Student s = student(c.getStudentId());
        BigDecimal amount = review != null && review.amount() != null ? money(review.amount()) : c.getAmount();
        String note = trim(review == null ? null : review.note());
        FeeReceipt r = allocateAndIssue(s, null, amount, "UPI", c.getTransactionRef(),
            "Paid by UPI on " + c.getPaidOn() + (note != null ? ". " + note : ""), FeeReceipt.PARENT_UPI, c.getId());
        c.verify(accessScope.currentUserId(), r.getId(), amount.compareTo(c.getAmount()) != 0
            ? "Received ₹" + plain(amount) + " (reported ₹" + plain(c.getAmount()) + ")" + (note != null ? ". " + note : "") : note);
        claims.save(c);
        notifications.notify(new NotificationMessage(c.getSchoolId(), c.getParentUserId(), "Payment received: ₹" + plain(amount) + " for " + s.getFirstName(),
            "Your UPI payment (" + c.getTransactionRef() + ") is confirmed. Receipt " + r.getReceiptNumber() + " is ready to download.", "FEES", PARENT_LINK));
        activityLog.recordByCurrentUser(c.getSchoolId(), "FEE_UPI_VERIFIED", "FEE_CLAIM", c.getId(), Map.of("receipt", r.getReceiptNumber(), "amount", amount));
        return claimViews(List.of(c)).get(0);
    }

    public ClaimView reject(UUID claimId, Review review) {
        FeePaymentClaim c = openClaim(claimId);
        String reason = trim(review == null ? null : review.note());
        if (reason == null || reason.length() < 5) throw new BusinessLogicException("Tell the parent why (at least 5 characters)");
        if (reason.length() > 500) throw new BusinessLogicException("The reason is too long");
        c.reject(accessScope.currentUserId(), reason);
        claims.save(c);
        notifications.notify(new NotificationMessage(c.getSchoolId(), c.getParentUserId(), "UPI payment not confirmed: " + c.getTransactionRef(),
            reason + " Please check the transaction number, or contact the office.", "FEES", PARENT_LINK));
        activityLog.recordByCurrentUser(c.getSchoolId(), "FEE_UPI_REJECTED", "FEE_CLAIM", c.getId(), Map.of("reason", reason));
        return claimViews(List.of(c)).get(0);
    }

    @Transactional(readOnly = true)
    public String proofOf(UUID claimId) {
        FeePaymentClaim c = claims.findById(claimId).orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        tenantGuard.assertSchoolAccessible(c.getSchoolId());
        AccessScopeService.Scope scope = accessScope.currentScope();
        boolean mine = Objects.equals(c.getParentUserId(), accessScope.currentUserId());
        if (!mine && !isOffice(scope)) throw new AccessDeniedException("Not yours to see");
        if (c.getProofRef() == null) throw new ResourceNotFoundException("No screenshot");
        return c.getProofRef();
    }

    private FeePaymentClaim openClaim(UUID claimId) {
        FeePaymentClaim c = claims.findById(claimId).orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        tenantGuard.assertSchoolAccessible(c.getSchoolId());
        if (!FeePaymentClaim.SUBMITTED.equals(c.getStatus())) throw new BusinessLogicException("This payment has already been " + c.getStatus().toLowerCase(Locale.ROOT));
        return c;
    }

    // ================================================================ receipts

    /** One receipt, for its PDF: the parent of the child, or the office. */
    @Transactional(readOnly = true)
    public ReceiptView receipt(UUID receiptId) {
        FeeReceipt r = receipts.findById(receiptId).orElseThrow(() -> new ResourceNotFoundException("Receipt not found"));
        tenantGuard.assertSchoolAccessible(r.getSchoolId());
        AccessScopeService.Scope scope = accessScope.currentScope();
        if (!isOffice(scope) && !scope.studentIds().contains(r.getStudentId())) throw new AccessDeniedException("Not your receipt");
        return receiptViews(List.of(r)).get(0);
    }

    // ================================================================ day book

    @Transactional(readOnly = true)
    public DayBook dayBook(UUID schoolId, LocalDate date) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDate day = date == null ? LocalDate.now() : date;
        LocalDateTime from = day.atStartOfDay(), to = day.plusDays(1).atStartOfDay();
        List<FeeReceipt> received = receipts.findBySchoolIdAndReceiptDateGreaterThanEqualAndReceiptDateLessThanOrderByReceiptDate(schoolId, from, to);
        List<FeeReceipt> reversed = receipts.findBySchoolIdAndReversedAtGreaterThanEqualAndReversedAtLessThanOrderByReversedAt(schoolId, from, to);
        // Money in: every receipt taken this day except one cancelled as entered by mistake (that money never came).
        // A receipt later refunded did bring money in; the refund goes out as its own line on the day it is given.
        List<FeeReceipt> in = received.stream().filter(FeeLedgerService::broughtMoneyIn).toList();
        List<FeeReceipt> refunds = reversed.stream().filter(r -> r.getRefundMode() != null).toList();
        Map<String, List<FeeReceipt>> byMode = in.stream().collect(Collectors.groupingBy(r -> r.getPaymentMode() == null ? "OTHER" : r.getPaymentMode(), TreeMap::new, Collectors.toList()));
        List<ModeTotal> modes = byMode.entrySet().stream().map(e -> new ModeTotal(e.getKey(), e.getValue().size(), total(e.getValue()))).toList();
        Map<String, BigDecimal> out = refunds.stream().collect(Collectors.groupingBy(FeeReceipt::getRefundMode, Collectors.reducing(BigDecimal.ZERO, FeeReceipt::getTotal, BigDecimal::add)));
        BigDecimal cashIn = total(byMode.getOrDefault("CASH", List.of())), upiIn = total(byMode.getOrDefault("UPI", List.of()));
        BigDecimal cash = cashIn.subtract(out.getOrDefault("CASH", BigDecimal.ZERO));
        BigDecimal upi = upiIn.subtract(out.getOrDefault("UPI", BigDecimal.ZERO));
        BigDecimal otherOut = out.entrySet().stream().filter(e -> !"CASH".equals(e.getKey()) && !"UPI".equals(e.getKey())).map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal other = total(in).subtract(cashIn).subtract(upiIn).subtract(otherOut);
        Closing closing = daybook.findById(new FeeDaybookClosing.Key(schoolId, day)).map(c -> new Closing(c.getCashExpected(), c.getCashCounted(),
            c.getCashCounted().subtract(c.getCashExpected()), c.isUpiMatched(), c.getNote(), c.getClosedByName(), c.getClosedAt())).orElse(null);
        return new DayBook(day, modes, total(in), total(refunds), cash, upi, other,
            receiptViews(received), receiptViews(reversed), (int) claims.countBySchoolIdAndStatus(schoolId, FeePaymentClaim.SUBMITTED), closing);
    }

    /** False only for a receipt cancelled because it was entered by mistake: no money changed hands. */
    static boolean broughtMoneyIn(FeeReceipt r) {
        return r.isActive() || r.getRefundMode() != null;
    }

    /** Records the day's cash count against the receipts. Can be redone the same day if the count changes. */
    public DayBook closeDay(CloseDay req) {
        if (req == null || req.schoolId() == null) throw new BusinessLogicException("Choose the school");
        LocalDate day = req.date() == null ? LocalDate.now() : req.date();
        if (day.isAfter(LocalDate.now())) throw new BusinessLogicException("A day can't be closed before it happens");
        if (req.cashCounted() == null || req.cashCounted().signum() < 0) throw new BusinessLogicException("Enter the cash counted (0 if none)");
        DayBook book = dayBook(req.schoolId(), day);
        String note = trim(req.note());
        BigDecimal diff = req.cashCounted().subtract(book.cashExpected());
        if (diff.signum() != 0 && note == null) throw new BusinessLogicException("The cash is ₹" + plain(diff.abs()) + (diff.signum() > 0 ? " over" : " short") + ". Add a note explaining it.");
        UUID me = accessScope.currentUserId();
        FeeDaybookClosing c = daybook.findById(new FeeDaybookClosing.Key(req.schoolId(), day)).orElseGet(() -> new FeeDaybookClosing(req.schoolId(), day));
        c.close(book.cashExpected(), req.cashCounted(), book.upiExpected(), book.otherExpected(), req.upiMatched(), note, me, nameOfUser(me));
        daybook.save(c);
        activityLog.recordByCurrentUser(req.schoolId(), "FEE_DAY_CLOSED", "SCHOOL", req.schoolId(),
            Map.of("date", day.toString(), "cashExpected", book.cashExpected(), "cashCounted", req.cashCounted()));
        return dayBook(req.schoolId(), day);
    }

    // ================================================================ settings

    @Transactional(readOnly = true)
    public PaymentSettings settings(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        FeeSettings s = fees.settingsOf(schoolId);
        return new PaymentSettings(s.getUpiId(), s.getUpiPayeeName(), s.getUpiQrRef() != null, s.getPaymentNote(), s.getReceiptPrefix(),
            s.getSiblingDiscountPercent(), s.getYearlyDiscountPercent(), fees.nextReceiptNumber(schoolId), isLead(accessScope.currentScope()));
    }

    public PaymentSettings saveSettings(UUID schoolId, SettingsInput in) {
        tenantGuard.assertSchoolAccessible(schoolId);
        requireLead("Only the school admin or principal changes where parents pay");
        if (in == null) throw new BusinessLogicException("Nothing to save");
        FeeSettings s = fees.settingsOf(schoolId);
        String upi = trim(in.upiId());
        if (upi != null && !UPI_ID.matcher(upi).matches()) throw new BusinessLogicException("That doesn't look like a UPI ID (it should look like schoolname@okbank)");
        String payee = trim(in.payeeName());
        if (payee != null && payee.length() > 100) throw new BusinessLogicException("The payee name is too long");
        String prefix = trim(in.receiptPrefix());
        prefix = prefix == null ? "RCPT" : prefix.toUpperCase(Locale.ROOT);
        if (!prefix.matches("[A-Z0-9-]{1,12}")) throw new BusinessLogicException("The receipt prefix can use letters, numbers and - (up to 12)");
        BigDecimal sibling = in.siblingDiscountPercent() == null ? BigDecimal.ZERO : in.siblingDiscountPercent();
        if (sibling.signum() < 0 || sibling.compareTo(BigDecimal.valueOf(50)) > 0) throw new BusinessLogicException("The sibling discount should be between 0 and 50%");
        String note = trim(in.paymentNote());
        if (note != null && note.length() > 500) throw new BusinessLogicException("The note for parents is too long");
        String oldUpi = s.getUpiId();
        if (Boolean.TRUE.equals(in.removeQr())) {
            if (files != null && s.getUpiQrRef() != null) files.deleteReference(s.getUpiQrRef());
            s.setUpiQrRef(null);
        }
        if (in.qrDataUrl() != null && !in.qrDataUrl().isBlank()) {
            String old = s.getUpiQrRef();
            s.setUpiQrRef(store(schoolId, in.qrDataUrl(), QR_TYPES, "Upload the QR as a JPG or PNG"));
            if (old != null && files != null) files.deleteReference(old);
        }
        s.setUpiId(upi);
        s.setUpiPayeeName(payee);
        s.setReceiptPrefix(prefix);
        s.setSiblingDiscountPercent(sibling.setScale(2, RoundingMode.HALF_UP));
        s.setPaymentNote(note);
        fees.saveSettings(s);
        // A changed UPI ID is where fraud would show up: always on the audit trail.
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("upiChanged", !Objects.equals(oldUpi, upi));
        details.put("upiId", upi == null ? "" : upi);
        details.put("receiptPrefix", prefix);
        details.put("siblingDiscountPercent", sibling);
        activityLog.recordByCurrentUser(schoolId, "FEE_PAYMENT_SETTINGS_CHANGED", "SCHOOL", schoolId, details);
        return settings(schoolId);
    }

    @Transactional(readOnly = true)
    public String qrOf(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        String ref = fees.settingsOf(schoolId).getUpiQrRef();
        if (ref == null) throw new ResourceNotFoundException("No QR uploaded");
        return ref;
    }

    @Transactional(readOnly = true)
    public String qrForChild(UUID studentId) {
        return qrOf(ownChild(studentId).getSchoolId());
    }

    // ================================================================ sibling discount

    /**
     * Brothers and sisters are found by a shared parent login or the same parent phone. The
     * eldest (first admitted) pays in full; the others get the school's sibling percentage on
     * each fee line that has no discount yet. Preview first, then apply.
     */
    public SiblingPlan siblingDiscount(UUID schoolId, UUID academicYearId, boolean apply) {
        tenantGuard.assertSchoolAccessible(schoolId);
        if (apply) requireLead("Only the school admin or principal gives discounts in bulk");
        BigDecimal percent = fees.settingsOf(schoolId).getSiblingDiscountPercent();
        if (percent == null || percent.signum() <= 0) throw new BusinessLogicException("Set the sibling discount percentage first");
        List<Student> active = students.findBySchoolIdAndStatusIn(schoolId, List.of(StudentStatus.ACTIVE, StudentStatus.ADMITTED));
        List<List<Student>> families = families(active, parentLinks.findByStudentIdIn(active.stream().map(Student::getId).toList()));
        String reason = "Sibling discount (" + plain(percent) + "%)";
        List<List<SiblingChild>> groups = new ArrayList<>();
        int toApply = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (List<Student> fam : families) {
            List<SiblingChild> kids = new ArrayList<>();
            for (int i = 0; i < fam.size(); i++) {
                Student s = fam.get(i);
                boolean eldest = i == 0;
                List<SiblingLine> lines = new ArrayList<>();
                for (StudentFee sf : linesOf(s.getId(), academicYearId)) {
                    String cat = sf.getFeeStructure().getCategory().getName();
                    BigDecimal d = fees.fullSessionAmount(sf).multiply(percent).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
                    String outcome;
                    if (eldest) outcome = "ELDEST";
                    else if (sf.getDiscountReason() != null && sf.getDiscountReason().startsWith("Sibling discount")) outcome = "ALREADY";
                    else if (nz(sf.getDiscountAmount()).signum() > 0) outcome = "OTHER_DISCOUNT";
                    else outcome = "WILL_APPLY";
                    if ("WILL_APPLY".equals(outcome)) {
                        toApply++;
                        total = total.add(d);
                        if (apply) {
                            sf.setDiscountAmount(d);
                            sf.setDiscountReason(reason);
                            fees.refreshStatus(sf);
                            studentFees.save(sf);
                        }
                    }
                    lines.add(new SiblingLine(sf.getId(), cat, "WILL_APPLY".equals(outcome) || "ALREADY".equals(outcome) ? ("ALREADY".equals(outcome) ? nz(sf.getDiscountAmount()) : d) : BigDecimal.ZERO, apply && "WILL_APPLY".equals(outcome) ? "APPLIED" : outcome));
                }
                kids.add(new SiblingChild(s.getId(), name(s), className(s.getClassId()), eldest, lines));
            }
            groups.add(kids);
        }
        if (apply && toApply > 0) {
            activityLog.recordByCurrentUser(schoolId, "FEE_SIBLING_DISCOUNT_APPLIED", "SCHOOL", schoolId,
                Map.of("lines", toApply, "total", total, "percent", percent));
        }
        return new SiblingPlan(percent, families.size(), toApply, total, apply, groups);
    }

    /** Groups children who share a parent login or a parent phone; only groups of two or more, eldest first. */
    static List<List<Student>> families(List<Student> kids, List<ParentStudentLink> links) {
        Map<UUID, UUID> parent = new HashMap<>();
        kids.forEach(k -> parent.put(k.getId(), k.getId()));
        Function<UUID, UUID> find = new Function<>() {
            public UUID apply(UUID x) {
                UUID p = parent.get(x);
                if (p.equals(x)) return x;
                UUID root = this.apply(p);
                parent.put(x, root);
                return root;
            }
        };
        Map<String, UUID> firstByKey = new HashMap<>();
        for (ParentStudentLink l : links) {
            if (!parent.containsKey(l.getStudentId())) continue;
            union(parent, find, firstByKey.computeIfAbsent("u:" + l.getParentUserId(), k -> l.getStudentId()), l.getStudentId());
        }
        for (Student k : kids) {
            String digits = k.getParentPhone() == null ? "" : k.getParentPhone().replaceAll("\\D", "");
            if (digits.length() < 10) continue;
            union(parent, find, firstByKey.computeIfAbsent("p:" + digits.substring(digits.length() - 10), x -> k.getId()), k.getId());
        }
        Map<UUID, List<Student>> groups = new LinkedHashMap<>();
        for (Student k : kids) groups.computeIfAbsent(find.apply(k.getId()), x -> new ArrayList<>()).add(k);
        Comparator<Student> eldestFirst = Comparator.comparing(Student::getAdmissionDate, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Student::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(s -> Objects.toString(s.getAdmissionNumber(), ""));
        return groups.values().stream().filter(g -> g.size() > 1).map(g -> g.stream().sorted(eldestFirst).toList()).toList();
    }

    private static void union(Map<UUID, UUID> parent, Function<UUID, UUID> find, UUID a, UUID b) {
        UUID ra = find.apply(a), rb = find.apply(b);
        if (!ra.equals(rb)) parent.put(rb, ra);
    }

    // ================================================================ helpers

    private List<StudentFee> linesOf(UUID studentId, UUID academicYearId) {
        return studentFees.findByStudentId(studentId).stream()
            .filter(sf -> academicYearId == null || academicYearId.equals(sf.getFeeStructure().getAcademicYearId()))
            .sorted(Comparator.comparing((StudentFee sf) -> !fees.isMonthly(sf)).thenComparing(sf -> sf.getFeeStructure().getCategory().getName()))
            .toList();
    }

    private List<ReceiptView> receiptViews(List<FeeReceipt> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, List<FeePayment>> lines = payments.findByReceiptIdIn(list.stream().map(FeeReceipt::getId).toList()).stream()
            .collect(Collectors.groupingBy(FeePayment::getReceiptId));
        Map<UUID, Student> kids = students.findAllById(list.stream().map(FeeReceipt::getStudentId).collect(Collectors.toSet())).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, String> who = names(list.stream().map(FeeReceipt::getCreatedBy).filter(Objects::nonNull).collect(Collectors.toSet()));
        return list.stream().map(r -> {
            Student s = kids.get(r.getStudentId());
            List<ReceiptLine> ls = lines.getOrDefault(r.getId(), List.of()).stream().map(p -> new ReceiptLine(
                p.getStudentFee().getFeeStructure().getCategory().getName(), p.getAmountPaid(), p.getDiscountGiven(), period(p))).toList();
            return new ReceiptView(r.getId(), r.getReceiptNumber(), r.getReceiptDate(), r.getStudentId(), s == null ? "Student" : name(s),
                s == null ? null : s.getAdmissionNumber(), s == null ? null : className(s.getClassId()), r.getTotal(), r.getPaymentMode(),
                r.getTransactionId(), r.getRemarks(), r.getSource(), r.getStatus(), r.getReversedAt(), r.getReversalReason(), r.getRefundMode(),
                r.getCreatedBy() == null ? null : who.get(r.getCreatedBy()), ls);
        }).toList();
    }

    /** "Apr–Jun 2026" for monthly lines. */
    private String period(FeePayment p) {
        if (p.getMonthFrom() == null || p.getMonthTo() == null) return null;
        LocalDate start = fees.sessionStart(p.getStudentFee());
        if (start == null) return "Months " + p.getMonthFrom() + "–" + p.getMonthTo();
        YearMonth a = YearMonth.from(start).plusMonths(p.getMonthFrom() - 1), b = YearMonth.from(start).plusMonths(p.getMonthTo() - 1);
        return a.equals(b) ? a.format(MONTH) : a.getYear() == b.getYear()
            ? a.format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)) + "–" + b.format(MONTH) : a.format(MONTH) + "–" + b.format(MONTH);
    }

    private List<ClaimView> claimViews(List<FeePaymentClaim> list) {
        if (list.isEmpty()) return List.of();
        Map<UUID, Student> kids = students.findAllById(list.stream().map(FeePaymentClaim::getStudentId).collect(Collectors.toSet())).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, String> parents = names(list.stream().map(FeePaymentClaim::getParentUserId).collect(Collectors.toSet()));
        Map<UUID, String> numbers = receipts.findAllById(list.stream().map(FeePaymentClaim::getReceiptId).filter(Objects::nonNull).toList()).stream()
            .collect(Collectors.toMap(FeeReceipt::getId, FeeReceipt::getReceiptNumber));
        Map<UUID, BigDecimal> balance = new HashMap<>();
        return list.stream().map(c -> {
            Student s = kids.get(c.getStudentId());
            BigDecimal due = FeePaymentClaim.SUBMITTED.equals(c.getStatus())
                ? balance.computeIfAbsent(c.getStudentId(), id -> linesOf(id, null).stream().map(fees::outstanding).reduce(BigDecimal.ZERO, BigDecimal::add)) : null;
            return new ClaimView(c.getId(), c.getStudentId(), s == null ? "Student" : name(s), s == null ? null : className(s.getClassId()),
                parents.getOrDefault(c.getParentUserId(), "Parent"), c.getAmount(), c.getTransactionRef(), c.getPaidOn(), c.getNote(),
                c.getProofRef() != null, c.getStatus(), c.getReviewNote(), c.getCreatedAt(), c.getReviewedAt(),
                c.getReceiptId() == null ? null : numbers.get(c.getReceiptId()), c.getReceiptId(), due);
        }).toList();
    }

    private Student ownChild(UUID studentId) {
        Student s = student(studentId);
        tenantGuard.assertSchoolAccessible(s.getSchoolId());
        if (!accessScope.currentScope().studentIds().contains(s.getId())) throw new AccessDeniedException("You can see fees only for your own child");
        return s;
    }

    private Student student(UUID id) {
        if (id == null) throw new BusinessLogicException("Choose the student");
        return students.findById(id).orElseThrow(() -> new ResourceNotFoundException("Student not found"));
    }

    private void notifyParents(Student s, String title, String body) {
        parentLinks.findByStudentId(s.getId()).stream().map(ParentStudentLink::getParentUserId).distinct()
            .forEach(p -> notifications.notify(new NotificationMessage(s.getSchoolId(), p, title, body, "FEES", PARENT_LINK)));
    }

    private Set<UUID> office(UUID schoolId) {
        return users.findBySchoolId(schoolId).stream().filter(u -> u.getRoles().stream().anyMatch(OFFICE::contains))
            .map(AppUser::getId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private String store(UUID schoolId, String dataUrl, Set<String> types, String message) {
        int comma = dataUrl.indexOf(',');
        String mime = dataUrl.startsWith("data:") && comma > 5 ? dataUrl.substring(5, comma).split(";")[0] : "";
        if (!types.contains(mime)) throw new BusinessLogicException(message);
        if (files == null) throw new BusinessLogicException("File storage is not available");
        return files.storeDataUrl(schoolId, PRIVATE_CATEGORY, dataUrl);
    }

    private void requireLead(String message) {
        if (!isLead(accessScope.currentScope())) throw new AccessDeniedException(message);
    }

    static boolean isLead(AccessScopeService.Scope scope) {
        return scope.roles() != null && scope.roles().stream().anyMatch(LEADS::contains);
    }

    static boolean isOffice(AccessScopeService.Scope scope) {
        return scope.roles() != null && scope.roles().stream().anyMatch(r -> OFFICE.contains(r) || r == UserRole.SUPER_ADMIN);
    }

    /** UPI references are 12-digit UTRs, but banks show others too: letters and digits only, 6 to 30. */
    static String normaliseRef(String raw) {
        String ref = raw == null ? "" : raw.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (!TXN_REF.matcher(ref).matches()) {
            throw new BusinessLogicException("Enter the UPI transaction number (UTR) from your payment app: 6 to 30 letters or digits, usually 12 digits");
        }
        return ref;
    }

    static String mode(String raw) {
        String m = raw == null ? "CASH" : raw.trim().toUpperCase(Locale.ROOT);
        if (!MODES.contains(m)) throw new BusinessLogicException("Choose how it was paid");
        return m;
    }

    static BigDecimal money(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new BusinessLogicException("Enter an amount more than zero");
        if (amount.scale() > 2 && amount.stripTrailingZeros().scale() > 2) throw new BusinessLogicException("Use rupees and paise only");
        if (amount.compareTo(new BigDecimal("10000000")) > 0) throw new BusinessLogicException("That amount is too large");
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    /** Display names by user id. A plain HashMap: lookups with a null id (old receipts have no collector) just miss. */
    private Map<UUID, String> names(Set<UUID> ids) {
        Map<UUID, String> out = new HashMap<>();
        if (!ids.isEmpty()) users.findAllById(ids).forEach(u -> out.putIfAbsent(u.getId(), u.getDisplayName()));
        return out;
    }

    private String nameOfUser(UUID id) {
        return id == null ? "Someone" : users.findById(id).map(AppUser::getDisplayName).orElse("Someone");
    }

    private String className(UUID classId) {
        return classId == null ? null : classes.findById(classId).map(AcademicClass::getName).orElse(null);
    }

    private static String name(Student s) {
        return (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim();
    }

    private static <T> BigDecimal sum(List<T> list, Function<T, BigDecimal> f) {
        return list.stream().map(f).map(FeeLedgerService::nz).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal total(List<FeeReceipt> list) {
        return list.stream().map(FeeReceipt::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal nz(BigDecimal b) {
        return b == null ? BigDecimal.ZERO : b;
    }

    static String plain(BigDecimal b) {
        return b == null ? "0" : b.stripTrailingZeros().toPlainString();
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
