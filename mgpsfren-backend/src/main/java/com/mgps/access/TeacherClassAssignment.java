package com.mgps.access;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "teacher_class_assignments")
public class TeacherClassAssignment {

    @Id
    private UUID id;

    @Column(name = "teacher_user_id", nullable = false)
    private UUID teacherUserId;

    @Column(name = "class_id", nullable = false)
    private UUID classId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    public TeacherClassAssignment() {
    }

    public TeacherClassAssignment(UUID id, UUID teacherUserId, UUID classId) {
        this.id = id;
        this.teacherUserId = teacherUserId;
        this.classId = classId;
    }

    public UUID getId() { return id; }
    public UUID getTeacherUserId() { return teacherUserId; }
    public UUID getClassId() { return classId; }
}
