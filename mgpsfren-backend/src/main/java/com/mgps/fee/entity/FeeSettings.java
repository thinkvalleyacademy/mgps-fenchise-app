package com.mgps.fee.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "fee_settings")
public class FeeSettings {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false, unique = true)
    private UUID schoolId;

    @Column(name = "upi_id", length = 100)
    private String upiId;

    @Column(name = "upi_payee_name", length = 100)
    private String upiPayeeName;

    @Column(name = "upi_qr_ref", length = 255)
    private String upiQrRef;

    @Column(name = "payment_note", length = 500)
    private String paymentNote;

    @Column(name = "receipt_prefix", nullable = false, length = 12)
    private String receiptPrefix = "RCPT";

    @Column(name = "sibling_discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal siblingDiscountPercent = BigDecimal.ZERO;

    @Column(name = "yearly_discount_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal yearlyDiscountPercent = new BigDecimal("5.00");

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    public FeeSettings() {
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getSchoolId() {
        return schoolId;
    }

    public void setSchoolId(UUID schoolId) {
        this.schoolId = schoolId;
    }

    public BigDecimal getYearlyDiscountPercent() {
        return yearlyDiscountPercent;
    }

    public void setYearlyDiscountPercent(BigDecimal yearlyDiscountPercent) {
        this.yearlyDiscountPercent = yearlyDiscountPercent;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public String getUpiId() { return upiId; }
    public void setUpiId(String upiId) { this.upiId = upiId; }
    public String getUpiPayeeName() { return upiPayeeName; }
    public void setUpiPayeeName(String upiPayeeName) { this.upiPayeeName = upiPayeeName; }
    public String getUpiQrRef() { return upiQrRef; }
    public void setUpiQrRef(String upiQrRef) { this.upiQrRef = upiQrRef; }
    public String getPaymentNote() { return paymentNote; }
    public void setPaymentNote(String paymentNote) { this.paymentNote = paymentNote; }
    public String getReceiptPrefix() { return receiptPrefix; }
    public void setReceiptPrefix(String receiptPrefix) { this.receiptPrefix = receiptPrefix; }
    public BigDecimal getSiblingDiscountPercent() { return siblingDiscountPercent; }
    public void setSiblingDiscountPercent(BigDecimal siblingDiscountPercent) { this.siblingDiscountPercent = siblingDiscountPercent; }
}
