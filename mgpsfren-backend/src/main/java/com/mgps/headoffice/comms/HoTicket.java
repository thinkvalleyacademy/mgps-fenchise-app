package com.mgps.headoffice.comms;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** A branch asking head office for help (#41): one subject, a thread of messages, open until someone closes it. */
@Entity
@Table(name = "ho_support_tickets", indexes = {
    @Index(name = "ix_ho_support_tickets_school", columnList = "school_id"),
    @Index(name = "ix_ho_support_tickets_status", columnList = "status")})
public class HoTicket {
    @Id public UUID id;
    @Column(name = "school_id", nullable = false) public UUID schoolId;
    @Column(name = "school_name", length = 200) public String schoolName;
    @Column(nullable = false, length = 200) public String subject;
    @Column(nullable = false, length = 20) public String category;
    /** OPEN (waiting for head office), ANSWERED (waiting for the branch) or CLOSED. */
    @Column(nullable = false, length = 20) public String status;
    @Column(name = "raised_by", nullable = false) public UUID raisedBy;
    @Column(name = "raised_by_name", length = 150) public String raisedByName;
    @Column(name = "created_at", nullable = false) public LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) public LocalDateTime updatedAt;
    @Column(name = "closed_at") public LocalDateTime closedAt;
}
