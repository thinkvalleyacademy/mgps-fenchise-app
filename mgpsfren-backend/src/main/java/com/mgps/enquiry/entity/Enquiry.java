package com.mgps.enquiry.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Enquiry Entity - Represents an inquiry submitted through the public website.
 * Stored in mgps_master database.
 */
@Entity
@Table(name = "enquiries")
public class Enquiry {

    @Id
    private UUID id;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    /** Optional: many parents only leave a phone number. */
    @Column(length = 255)
    private String email;

    @Column(name = "mobile_number", nullable = false, length = 20)
    private String mobileNumber;

    @Column(name = "student_class", length = 50)
    private String studentClass;

    @Column(columnDefinition = "TEXT")
    private String query;

    /** Stage: NEW, CONTACTED, VISIT_SCHEDULED, VISITED, ADMITTED, CLOSED (lost). Null on old rows = NEW. */
    @Column(length = 20)
    private String status;

    /** Internal follow-up notes (never shown publicly). */
    @Column(columnDefinition = "TEXT")
    private String notes;

    /** The branch the enquiry belongs to; null = not routed yet (head office assigns it). */
    @Column(name = "school_id")
    private UUID schoolId;

    /** WEBSITE, WALK_IN, PHONE, WHATSAPP, REFERRAL, SOCIAL, EVENT, OTHER. Null on old rows = WEBSITE. */
    @Column(length = 20)
    private String source;

    @Column(name = "child_name", length = 150)
    private String childName;

    @Column(name = "child_dob")
    private java.time.LocalDate childDob;

    /** Who in the branch is following it up. */
    @Column(name = "owner_user_id")
    private UUID ownerUserId;

    @Column(name = "owner_name", length = 150)
    private String ownerName;

    @Column(name = "next_follow_up")
    private java.time.LocalDate nextFollowUp;

    @Column(name = "lost_reason", length = 300)
    private String lostReason;

    /** When the branch first spoke to the family (for the first-response time). */
    @Column(name = "first_contact_at")
    private LocalDateTime firstContactAt;

    /** An earlier enquiry with the same mobile number, if this one repeats it. */
    @Column(name = "duplicate_of")
    private UUID duplicateOf;

    @Column(name = "converted_student_id")
    private UUID convertedStudentId;

    @Column(name = "converted_at")
    private LocalDateTime convertedAt;

    /** Last day a follow-up reminder went out, so it goes once a day. */
    @Column(name = "reminded_on")
    private java.time.LocalDate remindedOn;

    /** When the branch was told it missed the first-response time. */
    @Column(name = "sla_alerted_at")
    private LocalDateTime slaAlertedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public Enquiry() {
        this.id = UUID.randomUUID();
    }

    public Enquiry(UUID id, String fullName, String email, String mobileNumber, String studentClass, String query) {
        this.id = id != null ? id : UUID.randomUUID();
        this.fullName = fullName;
        this.email = email;
        this.mobileNumber = mobileNumber;
        this.studentClass = studentClass;
        this.query = query;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getMobileNumber() { return mobileNumber; }
    public void setMobileNumber(String mobileNumber) { this.mobileNumber = mobileNumber; }
    public String getStudentClass() { return studentClass; }
    public void setStudentClass(String studentClass) { this.studentClass = studentClass; }
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getChildName() { return childName; }
    public void setChildName(String childName) { this.childName = childName; }
    public java.time.LocalDate getChildDob() { return childDob; }
    public void setChildDob(java.time.LocalDate childDob) { this.childDob = childDob; }
    public UUID getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(UUID ownerUserId) { this.ownerUserId = ownerUserId; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public java.time.LocalDate getNextFollowUp() { return nextFollowUp; }
    public void setNextFollowUp(java.time.LocalDate nextFollowUp) { this.nextFollowUp = nextFollowUp; }
    public String getLostReason() { return lostReason; }
    public void setLostReason(String lostReason) { this.lostReason = lostReason; }
    public LocalDateTime getFirstContactAt() { return firstContactAt; }
    public void setFirstContactAt(LocalDateTime firstContactAt) { this.firstContactAt = firstContactAt; }
    public UUID getDuplicateOf() { return duplicateOf; }
    public void setDuplicateOf(UUID duplicateOf) { this.duplicateOf = duplicateOf; }
    public UUID getConvertedStudentId() { return convertedStudentId; }
    public void setConvertedStudentId(UUID convertedStudentId) { this.convertedStudentId = convertedStudentId; }
    public LocalDateTime getConvertedAt() { return convertedAt; }
    public void setConvertedAt(LocalDateTime convertedAt) { this.convertedAt = convertedAt; }
    public java.time.LocalDate getRemindedOn() { return remindedOn; }
    public void setRemindedOn(java.time.LocalDate remindedOn) { this.remindedOn = remindedOn; }
    public LocalDateTime getSlaAlertedAt() { return slaAlertedAt; }
    public void setSlaAlertedAt(LocalDateTime slaAlertedAt) { this.slaAlertedAt = slaAlertedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private String fullName;
        private String email;
        private String mobileNumber;
        private String studentClass;
        private String query;

        private Builder() {}

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder fullName(String fullName) { this.fullName = fullName; return this; }
        public Builder email(String email) { this.email = email; return this; }
        public Builder mobileNumber(String mobileNumber) { this.mobileNumber = mobileNumber; return this; }
        public Builder studentClass(String studentClass) { this.studentClass = studentClass; return this; }
        public Builder query(String query) { this.query = query; return this; }

        public Enquiry build() {
            return new Enquiry(id, fullName, email, mobileNumber, studentClass, query);
        }
    }
}
