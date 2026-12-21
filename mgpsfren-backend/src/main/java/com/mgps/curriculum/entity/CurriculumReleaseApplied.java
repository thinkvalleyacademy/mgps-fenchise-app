package com.mgps.curriculum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** One copy of a head-office release (version >= 1) or the built-in library (version 0) into a school's year. */
@Entity
@Table(name = "curriculum_release_applied")
public class CurriculumReleaseApplied {

    @Id
    private UUID id;

    @Column(nullable = false)
    private int version;

    @Column(name = "academic_year_id", nullable = false)
    private UUID academicYearId;

    @Column(name = "applied_at", nullable = false)
    private LocalDateTime appliedAt;

    @Column(name = "applied_by")
    private UUID appliedBy;

    @Column(name = "days_updated", nullable = false)
    private int daysUpdated;

    @Column(name = "days_kept", nullable = false)
    private int daysKept;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
    public UUID getAcademicYearId() { return academicYearId; }
    public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
    public LocalDateTime getAppliedAt() { return appliedAt; }
    public void setAppliedAt(LocalDateTime appliedAt) { this.appliedAt = appliedAt; }
    public UUID getAppliedBy() { return appliedBy; }
    public void setAppliedBy(UUID appliedBy) { this.appliedBy = appliedBy; }
    public int getDaysUpdated() { return daysUpdated; }
    public void setDaysUpdated(int daysUpdated) { this.daysUpdated = daysUpdated; }
    public int getDaysKept() { return daysKept; }
    public void setDaysKept(int daysKept) { this.daysKept = daysKept; }
}
