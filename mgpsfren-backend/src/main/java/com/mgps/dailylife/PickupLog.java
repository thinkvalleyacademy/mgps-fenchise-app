package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Who collected a child at the gate, when, and whether they were on the child's approved list. */
@Entity
@Table(name = "pickup_logs")
public class PickupLog {
    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "class_id") private UUID classId;
    @Column(name = "pickup_date", nullable = false) private LocalDate pickupDate;
    @Column(name = "picked_at", nullable = false) private LocalDateTime pickedAt;
    @Column(name = "collected_by", nullable = false, length = 160) private String collectedBy;
    @Column(length = 60) private String relation;
    @Column(nullable = false) private boolean authorised;
    @Column(length = 500) private String note;
    @Column(name = "recorded_by") private UUID recordedBy;
    @Column(name = "recorded_by_name", length = 160) private String recordedByName;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;

    protected PickupLog() {
    }

    public PickupLog(UUID schoolId, UUID studentId, UUID classId, LocalDateTime at, String collectedBy, String relation,
                     boolean authorised, String note, UUID recordedBy, String recordedByName) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.classId = classId;
        this.pickupDate = at.toLocalDate();
        this.pickedAt = at;
        this.collectedBy = collectedBy;
        this.relation = relation;
        this.authorised = authorised;
        this.note = note;
        this.recordedBy = recordedBy;
        this.recordedByName = recordedByName;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public UUID getClassId() { return classId; }
    public LocalDate getPickupDate() { return pickupDate; }
    public LocalDateTime getPickedAt() { return pickedAt; }
    public String getCollectedBy() { return collectedBy; }
    public String getRelation() { return relation; }
    public boolean isAuthorised() { return authorised; }
    public String getNote() { return note; }
    public String getRecordedByName() { return recordedByName; }
}
