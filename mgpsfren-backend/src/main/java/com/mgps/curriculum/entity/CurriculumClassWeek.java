package com.mgps.curriculum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** A class's slice of a curriculum week: its outcome and the Friday assessment checklist. */
@Entity
@Table(name = "curriculum_class_weeks")
public class CurriculumClassWeek {

    @Id
    private UUID id;

    @Column(name = "week_id", nullable = false)
    private UUID weekId;

    @Column(name = "class_id", nullable = false)
    private UUID classId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CurriculumTrack track;

    @Column(name = "learning_outcome", columnDefinition = "TEXT")
    private String learningOutcome;

    /** Newline-separated checklist items. */
    @Column(name = "assessment_checklist", columnDefinition = "TEXT")
    private String assessmentChecklist;

    /** Class-specific note, e.g. how Playgroup adapts the shared Play + Nursery plan. */
    @Column(name = "class_note", columnDefinition = "TEXT")
    private String classNote;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getWeekId() { return weekId; }
    public void setWeekId(UUID weekId) { this.weekId = weekId; }
    public UUID getClassId() { return classId; }
    public void setClassId(UUID classId) { this.classId = classId; }
    public CurriculumTrack getTrack() { return track; }
    public void setTrack(CurriculumTrack track) { this.track = track; }
    public String getLearningOutcome() { return learningOutcome; }
    public void setLearningOutcome(String learningOutcome) { this.learningOutcome = learningOutcome; }
    public String getAssessmentChecklist() { return assessmentChecklist; }
    public void setAssessmentChecklist(String assessmentChecklist) { this.assessmentChecklist = assessmentChecklist; }
    public String getClassNote() { return classNote; }
    public void setClassNote(String classNote) { this.classNote = classNote; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
