package com.mgps.student.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "student_attendance_records")
public class StudentAttendance {

    @Id
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "attendance_date", nullable = false)
    private LocalDate attendanceDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AttendanceStatus status;

    @Column(columnDefinition = "TEXT")
    private String remarks;

    /** Why the child was away (ABSENT / LEAVE / HALF_DAY): SICK, FAMILY, TRAVEL, FESTIVAL, OTHER or NOT_INFORMED. */
    @Column(name = "absence_reason", length = 20)
    private String absenceReason;

    /** When a LATE child arrived. */
    @Column(name = "arrived_at")
    private java.time.LocalTime arrivedAt;

    @Column(name = "marked_by")
    private UUID markedBy;

    @Column(name = "marked_by_name", length = 150)
    private String markedByName;

    /** Last time someone from school opened a WhatsApp message to the parent about this day. */
    @Column(name = "parent_contacted_at")
    private LocalDateTime parentContactedAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    public StudentAttendance() {
    }

    public StudentAttendance(UUID id, UUID studentId, LocalDate attendanceDate, AttendanceStatus status, String remarks,
                             LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.studentId = studentId;
        this.attendanceDate = attendanceDate;
        this.status = status;
        this.remarks = remarks;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getStudentId() { return studentId; }
    public void setStudentId(UUID studentId) { this.studentId = studentId; }
    public LocalDate getAttendanceDate() { return attendanceDate; }
    public void setAttendanceDate(LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
    public AttendanceStatus getStatus() { return status; }
    public void setStatus(AttendanceStatus status) { this.status = status; }
    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public String getAbsenceReason() { return absenceReason; }
    public void setAbsenceReason(String absenceReason) { this.absenceReason = absenceReason; }
    public java.time.LocalTime getArrivedAt() { return arrivedAt; }
    public void setArrivedAt(java.time.LocalTime arrivedAt) { this.arrivedAt = arrivedAt; }
    public UUID getMarkedBy() { return markedBy; }
    public void setMarkedBy(UUID markedBy) { this.markedBy = markedBy; }
    public String getMarkedByName() { return markedByName; }
    public void setMarkedByName(String markedByName) { this.markedByName = markedByName; }
    public LocalDateTime getParentContactedAt() { return parentContactedAt; }
    public void setParentContactedAt(LocalDateTime parentContactedAt) { this.parentContactedAt = parentContactedAt; }
}
