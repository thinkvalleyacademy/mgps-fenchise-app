package com.mgps.headoffice.comms;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** One message in a help request's thread, from the branch or from head office. */
@Entity
@Table(name = "ho_support_messages", indexes = @Index(name = "ix_ho_support_messages_ticket", columnList = "ticket_id"))
public class HoTicketMessage {
    @Id public UUID id;
    @Column(name = "ticket_id", nullable = false) public UUID ticketId;
    @Column(name = "from_head_office", nullable = false) public boolean fromHeadOffice;
    @Column(name = "author_id", nullable = false) public UUID authorId;
    @Column(name = "author_name", length = 150) public String authorName;
    @Column(nullable = false, columnDefinition = "TEXT") public String body;
    @Column(name = "created_at", nullable = false) public LocalDateTime createdAt;
}
