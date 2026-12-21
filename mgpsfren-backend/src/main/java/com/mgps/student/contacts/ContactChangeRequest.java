package com.mgps.student.contacts;

import com.mgps.common.crypto.EncryptedStringConverter;
import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/** A parent's proposed change to a child's emergency contacts and pickup list (tenant table). */
@Entity
@Table(name = "contact_change_requests")
public class ContactChangeRequest {

    public enum Status { PENDING, APPROVED, REJECTED, WITHDRAWN }

    @Id
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "requested_by_name", length = 200)
    private String requestedByName;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_name", columnDefinition = "TEXT")
    private String emergencyName;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_phone", columnDefinition = "TEXT")
    private String emergencyPhone;

    @Column(name = "emergency_relation", length = 30)
    private String emergencyRelation;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "guardian2_name", columnDefinition = "TEXT")
    private String guardian2Name;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "guardian2_phone", columnDefinition = "TEXT")
    private String guardian2Phone;

    @Column(name = "guardian2_relation", length = 30)
    private String guardian2Relation;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "pickup_people", columnDefinition = "TEXT")
    private String pickupPeople;

    @Column(name = "parent_note", length = 500)
    private String parentNote;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Column(name = "decided_by_name", length = 200)
    private String decidedByName;

    @Column(name = "decided_at")
    private LocalDateTime decidedAt;

    @Column(name = "decision_note", length = 500)
    private String decisionNote;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    protected ContactChangeRequest() {
    }

    public ContactChangeRequest(UUID studentId, UUID requestedBy, String requestedByName, ContactDtos.Contacts c, String note) {
        this.id = UUID.randomUUID();
        this.studentId = studentId;
        this.requestedBy = requestedBy;
        this.requestedByName = requestedByName;
        this.emergencyName = c.emergencyName();
        this.emergencyPhone = c.emergencyPhone();
        this.emergencyRelation = c.emergencyRelation();
        this.guardian2Name = c.guardian2Name();
        this.guardian2Phone = c.guardian2Phone();
        this.guardian2Relation = c.guardian2Relation();
        this.pickupPeople = c.pickupPeople();
        this.parentNote = note;
        this.createdAt = LocalDateTime.now();
    }

    public void decide(Status status, String by, String note) {
        this.status = status;
        this.decidedByName = by;
        this.decisionNote = note;
        this.decidedAt = LocalDateTime.now();
    }

    public ContactDtos.Contacts contacts() {
        return new ContactDtos.Contacts(emergencyName, emergencyPhone, emergencyRelation, guardian2Name, guardian2Phone,
            guardian2Relation, pickupPeople);
    }

    public UUID getId() { return id; }
    public UUID getStudentId() { return studentId; }
    public UUID getRequestedBy() { return requestedBy; }
    public String getRequestedByName() { return requestedByName; }
    public String getParentNote() { return parentNote; }
    public Status getStatus() { return status; }
    public String getDecidedByName() { return decidedByName; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
