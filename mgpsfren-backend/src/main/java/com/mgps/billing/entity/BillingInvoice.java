package com.mgps.billing.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A franchise invoice to a branch. Plan, branch and tax details are copied in, so later edits never change it. */
@Entity
@Table(name = "billing_invoices")
public class BillingInvoice {
    @Id
    private UUID id;
    @Column(nullable = false, unique = true, length = 30)
    private String number;
    @Column(name = "school_id", nullable = false)
    private UUID schoolId;
    @Column(name = "school_name", nullable = false, length = 200)
    private String schoolName;
    @Column(name = "school_gstin", length = 15)
    private String schoolGstin;
    @Column(name = "school_address", length = 400)
    private String schoolAddress;
    @Column(name = "plan_name", nullable = false, length = 100)
    private String planName;
    @Column(name = "billing_cycle", nullable = false, length = 20)
    private String cycle;
    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;
    @Column(name = "period_end", nullable = false)
    private LocalDate periodEnd;
    @Column(name = "issued_on", nullable = false)
    private LocalDate issuedOn;
    @Column(name = "due_on", nullable = false)
    private LocalDate dueOn;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal taxable;
    @Column(name = "gst_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal gstRate;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal cgst;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal sgst;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal igst;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal paid = BigDecimal.ZERO;
    /** DUE, PARTIAL, PAID or VOID. Overdue is worked out from the due date. */
    @Column(nullable = false, length = 20)
    private String status;
    @Column(name = "void_reason", length = 300)
    private String voidReason;
    /** Highest reminder sent (see BillingRules.reminderStage). */
    @Column(name = "reminder_stage", nullable = false)
    private int reminderStage;
    @Column(name = "created_by", length = 150)
    private String createdBy;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getNumber() { return number; }
    public void setNumber(String number) { this.number = number; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getSchoolName() { return schoolName; }
    public void setSchoolName(String schoolName) { this.schoolName = schoolName; }
    public String getSchoolGstin() { return schoolGstin; }
    public void setSchoolGstin(String schoolGstin) { this.schoolGstin = schoolGstin; }
    public String getSchoolAddress() { return schoolAddress; }
    public void setSchoolAddress(String schoolAddress) { this.schoolAddress = schoolAddress; }
    public String getPlanName() { return planName; }
    public void setPlanName(String planName) { this.planName = planName; }
    public String getCycle() { return cycle; }
    public void setCycle(String cycle) { this.cycle = cycle; }
    public LocalDate getPeriodStart() { return periodStart; }
    public void setPeriodStart(LocalDate d) { this.periodStart = d; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public void setPeriodEnd(LocalDate d) { this.periodEnd = d; }
    public LocalDate getIssuedOn() { return issuedOn; }
    public void setIssuedOn(LocalDate d) { this.issuedOn = d; }
    public LocalDate getDueOn() { return dueOn; }
    public void setDueOn(LocalDate d) { this.dueOn = d; }
    public BigDecimal getTaxable() { return taxable; }
    public void setTaxable(BigDecimal v) { this.taxable = v; }
    public BigDecimal getGstRate() { return gstRate; }
    public void setGstRate(BigDecimal v) { this.gstRate = v; }
    public BigDecimal getCgst() { return cgst; }
    public void setCgst(BigDecimal v) { this.cgst = v; }
    public BigDecimal getSgst() { return sgst; }
    public void setSgst(BigDecimal v) { this.sgst = v; }
    public BigDecimal getIgst() { return igst; }
    public void setIgst(BigDecimal v) { this.igst = v; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal v) { this.total = v; }
    public BigDecimal getPaid() { return paid; }
    public void setPaid(BigDecimal v) { this.paid = v; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getVoidReason() { return voidReason; }
    public void setVoidReason(String voidReason) { this.voidReason = voidReason; }
    public int getReminderStage() { return reminderStage; }
    public void setReminderStage(int s) { this.reminderStage = s; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime t) { this.createdAt = t; }

    public BigDecimal outstanding() { return "VOID".equals(status) ? BigDecimal.ZERO : total.subtract(paid); }
}
