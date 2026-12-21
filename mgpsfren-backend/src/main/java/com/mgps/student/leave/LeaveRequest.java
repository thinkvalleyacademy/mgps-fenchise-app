package com.mgps.student.leave;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/** A parent's leave application, or their explanation of a day the child was marked absent. */
@Entity
@Table(name = "leave_requests")
public class LeaveRequest {
    public static final String LEAVE = "LEAVE", EXPLANATION = "EXPLANATION";
    public static final String PENDING = "PENDING", APPROVED = "APPROVED", DECLINED = "DECLINED", CANCELLED = "CANCELLED";

    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "class_id") private UUID classId;
    @Column(name = "parent_user_id", nullable = false) private UUID parentUserId;
    @Column(name = "parent_name", length = 150) private String parentName;
    @Column(nullable = false, length = 12) private String kind;
    @Column(name = "from_date", nullable = false) private LocalDate fromDate;
    @Column(name = "to_date", nullable = false) private LocalDate toDate;
    @Column(nullable = false, length = 20) private String reason;
    @Column(columnDefinition = "TEXT") private String note;
    @Column(name = "attachment_ref", columnDefinition = "TEXT") private String attachmentRef;
    @Column(name = "attachment_name", length = 160) private String attachmentName;
    @Column(nullable = false, length = 12) private String status;
    @Column(name = "decided_by") private UUID decidedBy;
    @Column(name = "decided_by_name", length = 150) private String decidedByName;
    @Column(name = "decided_at") private LocalDateTime decidedAt;
    @Column(name = "decision_note", columnDefinition = "TEXT") private String decisionNote;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;

    protected LeaveRequest() {
    }

    public LeaveRequest(UUID schoolId, UUID studentId, UUID classId, UUID parentUserId, String parentName, String kind,
                        LocalDate from, LocalDate to, String reason, String note, LocalDateTime now) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.classId = classId;
        this.parentUserId = parentUserId;
        this.parentName = parentName;
        this.kind = kind;
        this.fromDate = from;
        this.toDate = to;
        this.reason = reason;
        this.note = note;
        this.status = EXPLANATION.equals(kind) ? APPROVED : PENDING;
        this.createdAt = now;
    }

    public void decide(String status, UUID by, String byName, String note, LocalDateTime at) {
        this.status = status;
        this.decidedBy = by;
        this.decidedByName = byName;
        this.decisionNote = note;
        this.decidedAt = at;
    }

    public boolean covers(LocalDate day) {
        return !day.isBefore(fromDate) && !day.isAfter(toDate);
    }

    public boolean isOpen() {
        return PENDING.equals(status) || APPROVED.equals(status);
    }

    public void attach(String ref, String name) { this.attachmentRef = ref; this.attachmentName = name; }
    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public UUID getClassId() { return classId; }
    public UUID getParentUserId() { return parentUserId; }
    public String getParentName() { return parentName; }
    public String getKind() { return kind; }
    public LocalDate getFromDate() { return fromDate; }
    public LocalDate getToDate() { return toDate; }
    public String getReason() { return reason; }
    public String getNote() { return note; }
    public String getAttachmentRef() { return attachmentRef; }
    public String getAttachmentName() { return attachmentName; }
    public String getStatus() { return status; }
    public UUID getDecidedBy() { return decidedBy; }
    public String getDecidedByName() { return decidedByName; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public String getDecisionNote() { return decisionNote; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
