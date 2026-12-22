package com.mgps.headoffice.comms;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** A circular or announcement sent by head office to one or more branches (#41). Kept in the master database. */
@Entity
@Table(name = "ho_circulars")
public class HoCircular {
    @Id public UUID id;
    @Column(nullable = false, length = 200) public String title;
    @Column(nullable = false, columnDefinition = "TEXT") public String body;
    @Column(name = "title_hi", length = 200) public String titleHi;
    @Column(name = "body_hi", columnDefinition = "TEXT") public String bodyHi;
    @Column(nullable = false, length = 20) public String category;
    @Column(nullable = false, length = 20) public String audience;
    @Column(name = "needs_ack", nullable = false) public boolean needsAck;
    @Column(name = "created_by", nullable = false) public UUID createdBy;
    @Column(name = "created_by_name", length = 150) public String createdByName;
    @Column(name = "created_at", nullable = false) public LocalDateTime createdAt;
}
