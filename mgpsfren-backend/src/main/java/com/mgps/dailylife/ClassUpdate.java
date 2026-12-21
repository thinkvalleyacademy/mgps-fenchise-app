package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** What the class did today, with photos, for every parent of the class. */
@Entity
@Table(name = "class_updates")
public class ClassUpdate {
    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "class_id", nullable = false) private UUID classId;
    @Column(name = "update_date", nullable = false) private LocalDate updateDate;
    @Column(nullable = false, length = 200) private String title;
    @Column(columnDefinition = "TEXT") private String body;
    @Column(name = "created_by") private UUID createdBy;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;

    protected ClassUpdate() {
    }

    public ClassUpdate(UUID schoolId, UUID classId, LocalDate date, String title, String body, UUID by) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.classId = classId;
        this.updateDate = date;
        this.title = title;
        this.body = body;
        this.createdBy = by;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getClassId() { return classId; }
    public LocalDate getUpdateDate() { return updateDate; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public UUID getCreatedBy() { return createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
