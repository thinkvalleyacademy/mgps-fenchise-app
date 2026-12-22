package com.mgps.headoffice.comms;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** One branch's copy of a head-office circular: whether it arrived, how many it went to, and who acknowledged it. */
@Entity
@Table(name = "ho_circular_branches", indexes = {
    @Index(name = "ix_ho_circular_branches_circular", columnList = "circular_id"),
    @Index(name = "ix_ho_circular_branches_school", columnList = "school_id")})
public class HoCircularBranch {
    @Id public UUID id;
    @Column(name = "circular_id", nullable = false) public UUID circularId;
    @Column(name = "school_id", nullable = false) public UUID schoolId;
    @Column(name = "school_name", length = 200) public String schoolName;
    /** The notice it became on the branch's board, in the branch database. */
    @Column(name = "announcement_id") public UUID announcementId;
    @Column(nullable = false) public int recipients;
    @Column(name = "delivered_at") public LocalDateTime deliveredAt;
    @Column(length = 300) public String error;
    @Column(name = "acknowledged_at") public LocalDateTime acknowledgedAt;
    @Column(name = "acknowledged_by") public UUID acknowledgedBy;
    @Column(name = "acknowledged_by_name", length = 150) public String acknowledgedByName;
}
