package com.mgps.curriculum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One class's plan for one school day. */
@Entity
@Table(name = "curriculum_day_plans")
public class CurriculumDayPlan {

    @Id
    private UUID id;

    @Column(name = "class_week_id", nullable = false)
    private UUID classWeekId;

    @Column(name = "class_id", nullable = false)
    private UUID classId;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", nullable = false, length = 10)
    private DayOfWeek dayOfWeek;

    @Column(name = "plan_date", nullable = false)
    private LocalDate planDate;

    @Column(length = 200)
    private String title;

    @Column(name = "home_connection", columnDefinition = "TEXT")
    private String homeConnection;

    @Column(name = "teacher_note", columnDefinition = "TEXT")
    private String teacherNote;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DayPlanStatus status = DayPlanStatus.PLANNED;

    /** True once anyone at the school edits the plan; library syncs then leave it alone. */
    @Column(nullable = false)
    private boolean customized;

    @Column(name = "completed_by")
    private UUID completedBy;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getClassWeekId() { return classWeekId; }
    public void setClassWeekId(UUID classWeekId) { this.classWeekId = classWeekId; }
    public UUID getClassId() { return classId; }
    public void setClassId(UUID classId) { this.classId = classId; }
    public DayOfWeek getDayOfWeek() { return dayOfWeek; }
    public void setDayOfWeek(DayOfWeek dayOfWeek) { this.dayOfWeek = dayOfWeek; }
    public LocalDate getPlanDate() { return planDate; }
    public void setPlanDate(LocalDate planDate) { this.planDate = planDate; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getHomeConnection() { return homeConnection; }
    public void setHomeConnection(String homeConnection) { this.homeConnection = homeConnection; }
    public String getTeacherNote() { return teacherNote; }
    public void setTeacherNote(String teacherNote) { this.teacherNote = teacherNote; }
    public DayPlanStatus getStatus() { return status; }
    public void setStatus(DayPlanStatus status) { this.status = status; }
    public boolean isCustomized() { return customized; }
    public void setCustomized(boolean customized) { this.customized = customized; }
    public UUID getCompletedBy() { return completedBy; }
    public void setCompletedBy(UUID completedBy) { this.completedBy = completedBy; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
