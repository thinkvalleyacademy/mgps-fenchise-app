package com.mgps.enquiry.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/** One step in an enquiry's history: created, a call or note, a stage change, an assignment, admission. */
@Entity
@Table(name = "enquiry_events", indexes = @Index(name = "idx_enquiry_events_enquiry", columnList = "enquiry_id, event_at"))
public class EnquiryEvent {
    public static final String CREATED = "CREATED", NOTE = "NOTE", STAGE = "STAGE", ASSIGNED = "ASSIGNED",
        FOLLOW_UP = "FOLLOW_UP", BRANCH = "BRANCH", CONVERTED = "CONVERTED", DETAILS = "DETAILS";

    @Id
    private UUID id;
    @Column(name = "enquiry_id", nullable = false)
    private UUID enquiryId;
    @Column(name = "event_at", nullable = false)
    private LocalDateTime at;
    @Column(name = "by_user_id")
    private UUID byUserId;
    @Column(name = "by_name", length = 150)
    private String byName;
    @Column(nullable = false, length = 20)
    private String type;
    @Column(name = "detail", columnDefinition = "TEXT")
    private String text;

    protected EnquiryEvent() {
    }

    public EnquiryEvent(UUID enquiryId, LocalDateTime at, UUID byUserId, String byName, String type, String text) {
        this.id = UUID.randomUUID();
        this.enquiryId = enquiryId;
        this.at = at;
        this.byUserId = byUserId;
        this.byName = byName;
        this.type = type;
        this.text = text;
    }

    public UUID getId() { return id; }
    public UUID getEnquiryId() { return enquiryId; }
    public LocalDateTime getAt() { return at; }
    public UUID getByUserId() { return byUserId; }
    public String getByName() { return byName; }
    public String getType() { return type; }
    public String getText() { return text; }
}
