package com.mgps.fee.ledger;

import com.mgps.communication.dto.CommunicationDtos.Attachment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class LedgerDtos {
    private LedgerDtos() {
    }

    /** One month of a monthly fee, or the single instalment of a one-time fee. Status: PAID, PART, OVERDUE, DUE, UPCOMING. */
    public record Instalment(int number, String label, LocalDate dueDate, BigDecimal amount, BigDecimal paid, String status) {
    }

    public record LineView(UUID studentFeeId, String category, String recurrence, BigDecimal amount, BigDecimal sessionTotal,
                           BigDecimal dueNow, BigDecimal paid, BigDecimal discount, String discountReason, BigDecimal fine,
                           String fineRule, BigDecimal balance, String status, String academicYearName, List<Instalment> schedule) {
    }

    public record ReceiptLine(String category, BigDecimal amount, BigDecimal discount, String period) {
    }

    public record ReceiptView(UUID receiptId, String receiptNumber, LocalDateTime date, UUID studentId, String studentName,
                              String admissionNumber, String className, BigDecimal total, String paymentMode, String transactionId,
                              String remarks, String source, String status, LocalDateTime reversedAt, String reversalReason,
                              String refundMode, String collectedBy, List<ReceiptLine> lines) {
    }

    public record ClaimView(UUID claimId, UUID studentId, String studentName, String className, String parentName,
                            BigDecimal amount, String transactionRef, LocalDate paidOn, String note, boolean hasProof,
                            String status, String reviewNote, LocalDateTime createdAt, LocalDateTime reviewedAt,
                            String receiptNumber, UUID receiptId, BigDecimal balanceDue) {
    }

    public record Upi(String upiId, String payeeName, boolean hasQr, String note) {
    }

    public record Totals(BigDecimal dueNow, BigDecimal paid, BigDecimal discount, BigDecimal fine, BigDecimal sessionTotal,
                         BigDecimal maxPayable, Instalment nextDue) {
    }

    public record Ledger(UUID studentId, String studentName, String admissionNumber, String className, String schoolName,
                         String schoolLogo, Totals totals, List<LineView> lines, List<ReceiptView> receipts,
                         List<ClaimView> claims, Upi upi) {
    }

    public record PayRequest(UUID schoolId, UUID studentId, UUID academicYearId, BigDecimal amount, String paymentMode,
                             String transactionId, String remarks) {
    }

    public record ClaimRequest(BigDecimal amount, String transactionRef, LocalDate paidOn, String note, Attachment proof) {
    }

    public record Review(BigDecimal amount, String note) {
    }

    public record Reverse(String reason, String refundMode) {
    }

    public record ModeTotal(String mode, int count, BigDecimal total) {
    }

    public record Closing(BigDecimal cashExpected, BigDecimal cashCounted, BigDecimal difference, boolean upiMatched,
                          String note, String closedByName, LocalDateTime closedAt) {
    }

    public record DayBook(LocalDate date, List<ModeTotal> byMode, BigDecimal received, BigDecimal refunded,
                          BigDecimal cashExpected, BigDecimal upiExpected, BigDecimal otherExpected,
                          List<ReceiptView> receipts, List<ReceiptView> reversed, int claimsPending, Closing closing) {
    }

    public record CloseDay(UUID schoolId, LocalDate date, BigDecimal cashCounted, boolean upiMatched, String note) {
    }

    public record PaymentSettings(String upiId, String payeeName, boolean hasQr, String paymentNote, String receiptPrefix,
                                  BigDecimal siblingDiscountPercent, BigDecimal yearlyDiscountPercent, String nextReceiptNumber,
                                  boolean canEdit) {
    }

    public record SettingsInput(String upiId, String payeeName, String qrDataUrl, Boolean removeQr, String paymentNote,
                                String receiptPrefix, BigDecimal siblingDiscountPercent) {
    }

    /** WILL_APPLY, ALREADY (has the sibling discount), OTHER_DISCOUNT (keeps its own), ELDEST (pays in full). */
    public record SiblingLine(UUID studentFeeId, String category, BigDecimal discount, String outcome) {
    }

    public record SiblingChild(UUID studentId, String name, String className, boolean eldest, List<SiblingLine> lines) {
    }

    public record SiblingPlan(BigDecimal percent, int families, int linesToApply, BigDecimal totalDiscount,
                              boolean applied, List<List<SiblingChild>> groups) {
    }
}
