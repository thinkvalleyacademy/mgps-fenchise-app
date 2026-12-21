package com.mgps.calendar;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "school_calendar_settings")
public class SchoolCalendarSettings {

    @Id
    @Column(name = "school_id")
    private UUID schoolId;

    /** Comma-separated DayOfWeek names, e.g. "SUNDAY" or "SATURDAY,SUNDAY". */
    @Column(name = "weekly_off", nullable = false, length = 80)
    private String weeklyOff = "SUNDAY";

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getWeeklyOff() { return weeklyOff; }
    public void setWeeklyOff(String weeklyOff) { this.weeklyOff = weeklyOff; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
