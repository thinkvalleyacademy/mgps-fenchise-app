package com.mgps.fee.ledger;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** One numbered receipt for a collection. Its fee lines are the fee_payments rows that point to it. */
@Entity
@Table(name = "fee_receipts")
public class FeeReceipt {
    public static final String ACTIVE = "ACTIVE";
    public static final String REVERSED = "REVERSED";
    public static final String OFFICE = "OFFICE";
    public static final String PARENT_UPI = "PARENT_UPI";

    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "receipt_number", nullable = false, unique = true, length = 50) private String receiptNumber;
    @Column(name = "receipt_date", nullable = false) private LocalDateTime receiptDate;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal total;
    @Column(name = "payment_mode", length = 50) private String paymentMode;
    @Column(name = "transaction_id", length = 100) private String transactionId;
    @Column(columnDefinition = "TEXT") private String remarks;
    @Column(nullable = false, length = 20) private String source = OFFICE;
    @Column(name = "claim_id") private UUID claimId;
    @Column(nullable = false, length = 20) private String status = ACTIVE;
    @Column(name = "reversed_at") private LocalDateTime reversedAt;
    @Column(name = "reversed_by") private UUID reversedBy;
    @Column(name = "reversal_reason", length = 500) private String reversalReason;
    @Column(name = "refund_mode", length = 50) private String refundMode;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;

    protected FeeReceipt() {
    }

    public FeeReceipt(UUID schoolId, UUID studentId, String receiptNumber, LocalDateTime date, BigDecimal total, String mode,
                      String transactionId, String remarks, String source, UUID claimId, UUID by) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.receiptNumber = receiptNumber;
        this.receiptDate = date;
        this.total = total;
        this.paymentMode = mode;
        this.transactionId = transactionId;
        this.remarks = remarks;
        this.source = source;
        this.claimId = claimId;
        this.createdBy = by;
        this.createdAt = LocalDateTime.now();
    }

    public void reverse(UUID by, String reason, String refundMode) {
        this.status = REVERSED;
        this.reversedAt = LocalDateTime.now();
        this.reversedBy = by;
        this.reversalReason = reason;
        this.refundMode = refundMode;
    }

    public boolean isActive() { return ACTIVE.equals(status); }
    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public String getReceiptNumber() { return receiptNumber; }
    public LocalDateTime getReceiptDate() { return receiptDate; }
    public BigDecimal getTotal() { return total; }
    public String getPaymentMode() { return paymentMode; }
    public String getTransactionId() { return transactionId; }
    public String getRemarks() { return remarks; }
    public String getSource() { return source; }
    public UUID getClaimId() { return claimId; }
    public String getStatus() { return status; }
    public LocalDateTime getReversedAt() { return reversedAt; }
    public String getReversalReason() { return reversalReason; }
    public String getRefundMode() { return refundMode; }
    public UUID getCreatedBy() { return createdBy; }
}
