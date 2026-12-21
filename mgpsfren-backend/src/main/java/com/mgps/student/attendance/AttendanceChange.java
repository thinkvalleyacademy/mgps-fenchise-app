package com.mgps.student.attendance;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** One change to a mark that had already been saved. */
@Entity
@Table(name = "student_attendance_changes")
public class AttendanceChange {
    @Id
    private UUID id;
    @Column(name = "school_id")
    private UUID schoolId;
    @Column(name = "student_id", nullable = false)
    private UUID studentId;
    @Column(name = "attendance_date", nullable = false)
    private LocalDate attendanceDate;
    @Column(name = "old_status", length = 20)
    private String oldStatus;
    @Column(name = "new_status", length = 20, nullable = false)
    private String newStatus;
    @Column(name = "old_reason", length = 20)
    private String oldReason;
    @Column(name = "new_reason", length = 20)
    private String newReason;
    @Column(columnDefinition = "TEXT")
    private String note;
    @Column(name = "after_window", nullable = false)
    private boolean afterWindow;
    @Column(name = "changed_by")
    private UUID changedBy;
    @Column(name = "changed_by_name", length = 150)
    private String changedByName;
    @Column(name = "changed_at", nullable = false)
    private LocalDateTime changedAt;

    protected AttendanceChange() {
    }

    public AttendanceChange(UUID schoolId, UUID studentId, LocalDate day, String oldStatus, String newStatus, String oldReason,
                            String newReason, String note, boolean afterWindow, UUID by, String byName) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.attendanceDate = day;
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.oldReason = oldReason;
        this.newReason = newReason;
        this.note = note;
        this.afterWindow = afterWindow;
        this.changedBy = by;
        this.changedByName = byName;
        this.changedAt = LocalDateTime.now();
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public LocalDate getAttendanceDate() { return attendanceDate; }
    public String getOldStatus() { return oldStatus; }
    public String getNewStatus() { return newStatus; }
    public String getOldReason() { return oldReason; }
    public String getNewReason() { return newReason; }
    public String getNote() { return note; }
    public boolean isAfterWindow() { return afterWindow; }
    public UUID getChangedBy() { return changedBy; }
    public String getChangedByName() { return changedByName; }
    public LocalDateTime getChangedAt() { return changedAt; }
}
