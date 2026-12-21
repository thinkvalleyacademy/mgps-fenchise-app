package com.mgps.staff.record;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "staff_documents")
public class StaffDocument {
    @Id
    private UUID id;
    @Column(name = "staff_id", nullable = false)
    private UUID staffId;
    @Column(name = "school_id", nullable = false)
    private UUID schoolId;
    @Column(name = "document_type", nullable = false, length = 60)
    private String documentType;
    @Column(name = "file_name")
    private String fileName;
    @Column(name = "file_url", nullable = false, columnDefinition = "TEXT")
    private String fileUrl;
    @Column(columnDefinition = "TEXT")
    private String remarks;
    @Column(name = "uploaded_by")
    private UUID uploadedBy;
    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;

    public StaffDocument() { }

    public StaffDocument(UUID staffId, UUID schoolId, String documentType, String fileName, String fileUrl, String remarks, UUID uploadedBy) {
        this.id = UUID.randomUUID();
        this.staffId = staffId;
        this.schoolId = schoolId;
        this.documentType = documentType;
        this.fileName = fileName;
        this.fileUrl = fileUrl;
        this.remarks = remarks;
        this.uploadedBy = uploadedBy;
        this.uploadedAt = LocalDateTime.now();
    }

    public UUID getId() { return id; }
    public UUID getStaffId() { return staffId; }
    public UUID getSchoolId() { return schoolId; }
    public String getDocumentType() { return documentType; }
    public String getFileName() { return fileName; }
    public String getFileUrl() { return fileUrl; }
    public String getRemarks() { return remarks; }
    public LocalDateTime getUploadedAt() { return uploadedAt; }
}
