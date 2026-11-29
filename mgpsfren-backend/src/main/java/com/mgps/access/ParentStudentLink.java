package com.mgps.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "parent_student_links")
public class ParentStudentLink {

    @Id
    private UUID id;

    @Column(name = "parent_user_id", nullable = false)
    private UUID parentUserId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "relationship", length = 30)
    private String relationship;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public ParentStudentLink() {
    }

    public ParentStudentLink(UUID id, UUID parentUserId, UUID studentId, String relationship) {
        this.id = id;
        this.parentUserId = parentUserId;
        this.studentId = studentId;
        this.relationship = relationship;
    }

    public UUID getId() { return id; }
    public UUID getParentUserId() { return parentUserId; }
    public UUID getStudentId() { return studentId; }
    public String getRelationship() { return relationship; }
}
