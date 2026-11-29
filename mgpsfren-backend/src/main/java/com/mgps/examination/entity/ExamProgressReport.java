package com.mgps.examination.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Descriptive assessment of one student for one exam/term: skill area ratings plus
 * an overall teacher remark. Lives alongside numeric marks; either can be used alone.
 */
@Entity
@Table(name = "exam_progress_reports")
public class ExamProgressReport {

    @Id
    private UUID id;

    @Column(name = "exam_id", nullable = false)
    private UUID examId;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "overall_remarks", columnDefinition = "TEXT")
    private String overallRemarks;

    @Column(name = "entered_by")
    private UUID enteredBy;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "exam_skill_ratings", joinColumns = @JoinColumn(name = "report_id"))
    @OrderBy("sortOrder ASC")
    private List<SkillRating> ratings = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public ExamProgressReport() {
    }

    public ExamProgressReport(UUID id, UUID examId, UUID studentId) {
        this.id = id;
        this.examId = examId;
        this.studentId = studentId;
    }

    public UUID getId() { return id; }
    public UUID getExamId() { return examId; }
    public UUID getStudentId() { return studentId; }
    public String getOverallRemarks() { return overallRemarks; }
    public void setOverallRemarks(String overallRemarks) { this.overallRemarks = overallRemarks; }
    public UUID getEnteredBy() { return enteredBy; }
    public void setEnteredBy(UUID enteredBy) { this.enteredBy = enteredBy; }
    public List<SkillRating> getRatings() { return ratings; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
