package com.mgps.fee.ledger;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A parent's report that they paid by UPI, waiting for the office to find it in the bank account. */
@Entity
@Table(name = "fee_payment_claims")
public class FeePaymentClaim {
    public static final String SUBMITTED = "SUBMITTED";
    public static final String VERIFIED = "VERIFIED";
    public static final String REJECTED = "REJECTED";

    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "parent_user_id", nullable = false) private UUID parentUserId;
    @Column(nullable = false, precision = 12, scale = 2) private BigDecimal amount;
    @Column(name = "transaction_ref", nullable = false, length = 40) private String transactionRef;
    @Column(name = "paid_on", nullable = false) private LocalDate paidOn;
    @Column(length = 500) private String note;
    @Column(name = "proof_ref", length = 255) private String proofRef;
    @Column(nullable = false, length = 20) private String status = SUBMITTED;
    @Column(name = "receipt_id") private UUID receiptId;
    @Column(name = "reviewed_by") private UUID reviewedBy;
    @Column(name = "reviewed_at") private LocalDateTime reviewedAt;
    @Column(name = "review_note", length = 500) private String reviewNote;
    @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;

    protected FeePaymentClaim() {
    }

    public FeePaymentClaim(UUID schoolId, UUID studentId, UUID parentUserId, BigDecimal amount, String transactionRef,
                           LocalDate paidOn, String note, String proofRef) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.parentUserId = parentUserId;
        this.amount = amount;
        this.transactionRef = transactionRef;
        this.paidOn = paidOn;
        this.note = note;
        this.proofRef = proofRef;
        this.createdAt = LocalDateTime.now();
    }

    void verify(UUID by, UUID receiptId, String note) {
        this.status = VERIFIED;
        this.receiptId = receiptId;
        this.reviewedBy = by;
        this.reviewedAt = LocalDateTime.now();
        this.reviewNote = note;
    }

    void reject(UUID by, String reason) {
        this.status = REJECTED;
        this.reviewedBy = by;
        this.reviewedAt = LocalDateTime.now();
        this.reviewNote = reason;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public UUID getParentUserId() { return parentUserId; }
    public BigDecimal getAmount() { return amount; }
    public String getTransactionRef() { return transactionRef; }
    public LocalDate getPaidOn() { return paidOn; }
    public String getNote() { return note; }
    public String getProofRef() { return proofRef; }
    public String getStatus() { return status; }
    public UUID getReceiptId() { return receiptId; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public String getReviewNote() { return reviewNote; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
