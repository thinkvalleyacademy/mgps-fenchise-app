package com.mgps.communication.query;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** A question a parent asks the school about one child, answered in a thread. */
@Entity
@Table(name = "parent_queries")
public class ParentQuery {

    public enum Status { OPEN, IN_PROGRESS, RESOLVED }

    @Id
    private UUID id;
    @Column(name = "school_id", nullable = false)
    private UUID schoolId;
    @Column(name = "student_id", nullable = false)
    private UUID studentId;
    @Column(name = "class_id")
    private UUID classId;
    @Column(name = "parent_user_id", nullable = false)
    private UUID parentUserId;
    @Column(nullable = false, length = 30)
    private String category;
    @Column(nullable = false, length = 200)
    private String subject;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.OPEN;
    @Column(name = "assigned_to")
    private UUID assignedTo;
    /** The other side wrote since this side last opened the thread. */
    @Column(name = "parent_unread", nullable = false)
    private boolean parentUnread = false;
    @Column(name = "school_unread", nullable = false)
    private boolean schoolUnread = true;
    @Column(name = "last_message_at", nullable = false)
    private LocalDateTime lastMessageAt;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
    @Column(name = "resolved_by")
    private UUID resolvedBy;
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    protected ParentQuery() {
    }

    public ParentQuery(UUID schoolId, UUID studentId, UUID classId, UUID parentUserId, String category, String subject) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.classId = classId;
        this.parentUserId = parentUserId;
        this.category = category;
        this.subject = subject;
        this.lastMessageAt = LocalDateTime.now();
    }

    /** A new message: the other side has something unread; a parent writing again reopens it. */
    void messageFrom(boolean fromSchool) {
        lastMessageAt = LocalDateTime.now();
        if (fromSchool) {
            parentUnread = true;
            if (status == Status.OPEN) status = Status.IN_PROGRESS;
        } else {
            schoolUnread = true;
            if (status == Status.RESOLVED) reopen();
        }
    }

    void assign(UUID userId) {
        assignedTo = userId;
        if (status == Status.OPEN) status = Status.IN_PROGRESS;
    }

    void resolve(UUID by) {
        status = Status.RESOLVED;
        resolvedAt = LocalDateTime.now();
        resolvedBy = by;
    }

    void reopen() {
        status = Status.IN_PROGRESS;
        resolvedAt = null;
        resolvedBy = null;
    }

    void seenBy(boolean school) {
        if (school) schoolUnread = false; else parentUnread = false;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public UUID getClassId() { return classId; }
    public UUID getParentUserId() { return parentUserId; }
    public String getCategory() { return category; }
    public String getSubject() { return subject; }
    public Status getStatus() { return status; }
    public UUID getAssignedTo() { return assignedTo; }
    public boolean isParentUnread() { return parentUnread; }
    public boolean isSchoolUnread() { return schoolUnread; }
    public LocalDateTime getLastMessageAt() { return lastMessageAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }
    public UUID getResolvedBy() { return resolvedBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
