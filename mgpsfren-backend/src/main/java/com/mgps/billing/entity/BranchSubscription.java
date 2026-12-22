package com.mgps.billing.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One per branch, in the master database. The plan itself stays on the school. */
@Entity
@Table(name = "branch_subscriptions")
public class BranchSubscription {
    @Id
    private UUID id;
    @Column(name = "school_id", nullable = false, unique = true)
    private UUID schoolId;
    /** TRIAL, ACTIVE or CANCELLED. */
    @Column(nullable = false, length = 20)
    private String status;
    @Column(name = "billing_cycle", nullable = false, length = 20)
    private String cycle;
    @Column(name = "trial_ends_on")
    private LocalDate trialEndsOn;
    @Column(name = "current_period_start")
    private LocalDate currentPeriodStart;
    @Column(name = "current_period_end")
    private LocalDate currentPeriodEnd;
    /** Last day covered by an invoice; renewals issue the next period from here. */
    @Column(name = "invoiced_through")
    private LocalDate invoicedThrough;
    @Column(length = 300)
    private String notes;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getCycle() { return cycle; }
    public void setCycle(String cycle) { this.cycle = cycle; }
    public LocalDate getTrialEndsOn() { return trialEndsOn; }
    public void setTrialEndsOn(LocalDate trialEndsOn) { this.trialEndsOn = trialEndsOn; }
    public LocalDate getCurrentPeriodStart() { return currentPeriodStart; }
    public void setCurrentPeriodStart(LocalDate d) { this.currentPeriodStart = d; }
    public LocalDate getCurrentPeriodEnd() { return currentPeriodEnd; }
    public void setCurrentPeriodEnd(LocalDate d) { this.currentPeriodEnd = d; }
    public LocalDate getInvoicedThrough() { return invoicedThrough; }
    public void setInvoicedThrough(LocalDate d) { this.invoicedThrough = d; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime t) { this.createdAt = t; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime t) { this.updatedAt = t; }
}
