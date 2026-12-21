package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** Something for the class to do at home, by an optional date. Parents tick it off. */
@Entity
@Table(name = "homework")
public class Homework {
    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "class_id", nullable = false) private UUID classId;
    @Column(nullable = false, length = 200) private String title;
    @Column(columnDefinition = "TEXT") private String details;
    @Column(name = "assigned_on", nullable = false) private LocalDate assignedOn;
    @Column(name = "due_on") private LocalDate dueOn;
    @Column(name = "attachment_ref", length = 255) private String attachmentRef;
    @Column(name = "attachment_name", length = 255) private String attachmentName;
    @Column(name = "created_by") private UUID createdBy;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at") private LocalDateTime updatedAt;

    protected Homework() {
    }

    public Homework(UUID schoolId, UUID classId, UUID by) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.classId = classId;
        this.createdBy = by;
    }

    void update(String title, String details, LocalDate assignedOn, LocalDate dueOn) {
        this.title = title;
        this.details = details;
        this.assignedOn = assignedOn;
        this.dueOn = dueOn;
    }

    void attach(String ref, String name) {
        this.attachmentRef = ref;
        this.attachmentName = name;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getClassId() { return classId; }
    public String getTitle() { return title; }
    public String getDetails() { return details; }
    public LocalDate getAssignedOn() { return assignedOn; }
    public LocalDate getDueOn() { return dueOn; }
    public String getAttachmentRef() { return attachmentRef; }
    public String getAttachmentName() { return attachmentName; }
    public UUID getCreatedBy() { return createdBy; }
}
