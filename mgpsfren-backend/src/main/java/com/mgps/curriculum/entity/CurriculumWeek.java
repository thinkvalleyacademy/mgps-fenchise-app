package com.mgps.curriculum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One teaching week of an academic year. The theme is shared by every class. */
@Entity
@Table(name = "curriculum_weeks")
public class CurriculumWeek {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false)
    private UUID schoolId;

    @Column(name = "academic_year_id", nullable = false)
    private UUID academicYearId;

    @Column(name = "week_no", nullable = false)
    private Integer weekNo;

    @Column(name = "month_name", nullable = false, length = 20)
    private String monthName;

    /** Monday of the week. */
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(nullable = false, length = 150)
    private String theme;

    @Column(length = 200)
    private String title;

    /** Parents don't see this week's plan (#60). */
    @Column(name = "hidden_from_parents", nullable = false)
    private boolean hiddenFromParents;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public boolean isHiddenFromParents() { return hiddenFromParents; }
    public void setHiddenFromParents(boolean hiddenFromParents) { this.hiddenFromParents = hiddenFromParents; }
    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public UUID getAcademicYearId() { return academicYearId; }
    public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
    public Integer getWeekNo() { return weekNo; }
    public void setWeekNo(Integer weekNo) { this.weekNo = weekNo; }
    public String getMonthName() { return monthName; }
    public void setMonthName(String monthName) { this.monthName = monthName; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public String getTheme() { return theme; }
    public void setTheme(String theme) { this.theme = theme; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
