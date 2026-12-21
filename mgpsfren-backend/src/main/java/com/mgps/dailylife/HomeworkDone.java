package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "homework_done")
@IdClass(HomeworkDone.Key.class)
public class HomeworkDone {
    @Id @Column(name = "homework_id") private UUID homeworkId;
    @Id @Column(name = "student_id") private UUID studentId;
    @Column(name = "marked_by") private UUID markedBy;
    @CreationTimestamp @Column(name = "marked_at", nullable = false, updatable = false) private LocalDateTime markedAt;

    protected HomeworkDone() {
    }

    public HomeworkDone(UUID homeworkId, UUID studentId, UUID markedBy) {
        this.homeworkId = homeworkId;
        this.studentId = studentId;
        this.markedBy = markedBy;
    }

    public UUID getHomeworkId() { return homeworkId; }
    public UUID getStudentId() { return studentId; }

    public static class Key implements Serializable {
        private UUID homeworkId;
        private UUID studentId;

        public Key() {
        }

        public Key(UUID homeworkId, UUID studentId) {
            this.homeworkId = homeworkId;
            this.studentId = studentId;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(homeworkId, k.homeworkId) && Objects.equals(studentId, k.studentId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(homeworkId, studentId);
        }
    }
}
