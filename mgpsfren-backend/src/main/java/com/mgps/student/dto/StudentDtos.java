package com.mgps.student.dto;

import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.StudentStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class StudentDtos {
    private StudentDtos() {
    }

    public static class StudentAdmissionRequest {
        /** Guardians, health, pickup and transport. Optional at admission. */
        private com.mgps.student.dto.StudentDetailsDto details;
        /** Admit even though the child's age does not suit the class. Recorded in the audit log. */
        private Boolean ageOverride;
        public com.mgps.student.dto.StudentDetailsDto getDetails() { return details; }
        public void setDetails(com.mgps.student.dto.StudentDetailsDto details) { this.details = details; }
        public Boolean getAgeOverride() { return ageOverride; }
        public void setAgeOverride(Boolean ageOverride) { this.ageOverride = ageOverride; }
        /** Set when admitting from an admission enquiry (#56): the enquiry is linked and marked admitted. */
        private java.util.UUID enquiryId;
        public java.util.UUID getEnquiryId() { return enquiryId; }
        public void setEnquiryId(java.util.UUID enquiryId) { this.enquiryId = enquiryId; }
        private UUID schoolId;
        private UUID academicYearId;
        private UUID classId;
        private UUID sectionId;
        private String firstName;
        private String lastName;
        private LocalDate dateOfBirth;
        private Gender gender;
        private String email;
        private String phone;
        private String address;
        private String parentName;
        private String parentPhone;
        private String medicalInfo;
        private String photoUrl;
        private List<UUID> feeStructureIds;

        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public UUID getAcademicYearId() { return academicYearId; }
        public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getSectionId() { return sectionId; }
        public void setSectionId(UUID sectionId) { this.sectionId = sectionId; }
        public String getFirstName() { return firstName; }
        public void setFirstName(String firstName) { this.firstName = firstName; }
        public String getLastName() { return lastName; }
        public void setLastName(String lastName) { this.lastName = lastName; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
        public Gender getGender() { return gender; }
        public void setGender(Gender gender) { this.gender = gender; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public String getParentName() { return parentName; }
        public void setParentName(String parentName) { this.parentName = parentName; }
        public String getParentPhone() { return parentPhone; }
        public void setParentPhone(String parentPhone) { this.parentPhone = parentPhone; }
        public String getMedicalInfo() { return medicalInfo; }
        public void setMedicalInfo(String medicalInfo) { this.medicalInfo = medicalInfo; }
        public String getPhotoUrl() { return photoUrl; }
        public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
        public List<UUID> getFeeStructureIds() { return feeStructureIds; }
        public void setFeeStructureIds(List<UUID> feeStructureIds) { this.feeStructureIds = feeStructureIds; }
    }

    public static class StudentUpdateRequest {
        private com.mgps.student.dto.StudentDetailsDto details;
        public com.mgps.student.dto.StudentDetailsDto getDetails() { return details; }
        public void setDetails(com.mgps.student.dto.StudentDetailsDto details) { this.details = details; }
        private String firstName;
        private String lastName;
        private LocalDate dateOfBirth;
        private Gender gender;
        private String email;
        private String phone;
        private String address;
        private String parentName;
        private String parentPhone;
        private String medicalInfo;
        private String photoUrl;

        public String getFirstName() { return firstName; }
        public void setFirstName(String firstName) { this.firstName = firstName; }
        public String getLastName() { return lastName; }
        public void setLastName(String lastName) { this.lastName = lastName; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
        public Gender getGender() { return gender; }
        public void setGender(Gender gender) { this.gender = gender; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public String getParentName() { return parentName; }
        public void setParentName(String parentName) { this.parentName = parentName; }
        public String getParentPhone() { return parentPhone; }
        public void setParentPhone(String parentPhone) { this.parentPhone = parentPhone; }
        public String getMedicalInfo() { return medicalInfo; }
        public void setMedicalInfo(String medicalInfo) { this.medicalInfo = medicalInfo; }
        public String getPhotoUrl() { return photoUrl; }
        public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
    }

    public static class StudentAssignmentRequest {
        private UUID academicYearId;
        private UUID classId;
        private UUID sectionId;

        public UUID getAcademicYearId() { return academicYearId; }
        public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getSectionId() { return sectionId; }
        public void setSectionId(UUID sectionId) { this.sectionId = sectionId; }
    }

    public static class StudentPromotionRequest {
        private UUID academicYearId;
        private UUID classId;
        private UUID sectionId;

        public UUID getAcademicYearId() { return academicYearId; }
        public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getSectionId() { return sectionId; }
        public void setSectionId(UUID sectionId) { this.sectionId = sectionId; }
    }

    public static class StudentTransferRequest {
        private String status;
        private LocalDate transferDate;

        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public LocalDate getTransferDate() { return transferDate; }
        public void setTransferDate(LocalDate transferDate) { this.transferDate = transferDate; }
    }

    public static class StudentAttendanceRequest {
        private LocalDate attendanceDate;
        private AttendanceStatus status;
        private String remarks;

        public LocalDate getAttendanceDate() { return attendanceDate; }
        public void setAttendanceDate(LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
        public AttendanceStatus getStatus() { return status; }
        public void setStatus(AttendanceStatus status) { this.status = status; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        private String absenceReason;
        private java.time.LocalTime arrivedAt;
        public String getAbsenceReason() { return absenceReason; }
        public void setAbsenceReason(String absenceReason) { this.absenceReason = absenceReason; }
        public java.time.LocalTime getArrivedAt() { return arrivedAt; }
        public void setArrivedAt(java.time.LocalTime arrivedAt) { this.arrivedAt = arrivedAt; }
    }

    public static class AttendanceSummaryResponse {
        private UUID studentId;
        private int totalDays;
        private int presentDays;
        private int absentDays;
        private int leaveDays;
        private double attendancePercentage;

        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public int getTotalDays() { return totalDays; }
        public void setTotalDays(int totalDays) { this.totalDays = totalDays; }
        public int getPresentDays() { return presentDays; }
        public void setPresentDays(int presentDays) { this.presentDays = presentDays; }
        public int getAbsentDays() { return absentDays; }
        public void setAbsentDays(int absentDays) { this.absentDays = absentDays; }
        public int getLeaveDays() { return leaveDays; }
        public void setLeaveDays(int leaveDays) { this.leaveDays = leaveDays; }
        public double getAttendancePercentage() { return attendancePercentage; }
        public void setAttendancePercentage(double attendancePercentage) { this.attendancePercentage = attendancePercentage; }
    }

    public static class StudentDocumentUploadRequest {
        private String documentType;
        private String documentNumber;
        private String fileName;
        private String fileUrl;
        private String remarks;

        public String getDocumentType() { return documentType; }
        public void setDocumentType(String documentType) { this.documentType = documentType; }
        public String getDocumentNumber() { return documentNumber; }
        public void setDocumentNumber(String documentNumber) { this.documentNumber = documentNumber; }
        public String getFileName() { return fileName; }
        public void setFileName(String fileName) { this.fileName = fileName; }
        public String getFileUrl() { return fileUrl; }
        public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
    }

    public static class StudentDocumentResponse {
        private UUID documentId;
        private UUID studentId;
        private UUID schoolId;
        private String documentType;
        private String documentNumber;
        private String fileName;
        private String fileUrl;
        private String remarks;
        private LocalDateTime uploadedAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public UUID getDocumentId() { return documentId; }
        public void setDocumentId(UUID documentId) { this.documentId = documentId; }
        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public String getDocumentType() { return documentType; }
        public void setDocumentType(String documentType) { this.documentType = documentType; }
        public String getDocumentNumber() { return documentNumber; }
        public void setDocumentNumber(String documentNumber) { this.documentNumber = documentNumber; }
        public String getFileName() { return fileName; }
        public void setFileName(String fileName) { this.fileName = fileName; }
        public String getFileUrl() { return fileUrl; }
        public void setFileUrl(String fileUrl) { this.fileUrl = fileUrl; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        public LocalDateTime getUploadedAt() { return uploadedAt; }
        public void setUploadedAt(LocalDateTime uploadedAt) { this.uploadedAt = uploadedAt; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public LocalDateTime getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    }

    public static class TransferCertificateResponse {
        private String certificateNumber;
        private UUID studentId;
        private UUID schoolId;
        private String studentName;
        private String admissionNumber;
        private UUID academicYearId;
        private UUID classId;
        private UUID sectionId;
        private LocalDate issueDate;
        private LocalDate transferDate;
        private StudentStatus status;
        private String parentName;
        private LocalDate dateOfBirth;

        public String getCertificateNumber() { return certificateNumber; }
        public void setCertificateNumber(String certificateNumber) { this.certificateNumber = certificateNumber; }
        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getAdmissionNumber() { return admissionNumber; }
        public void setAdmissionNumber(String admissionNumber) { this.admissionNumber = admissionNumber; }
        public UUID getAcademicYearId() { return academicYearId; }
        public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getSectionId() { return sectionId; }
        public void setSectionId(UUID sectionId) { this.sectionId = sectionId; }
        public LocalDate getIssueDate() { return issueDate; }
        public void setIssueDate(LocalDate issueDate) { this.issueDate = issueDate; }
        public LocalDate getTransferDate() { return transferDate; }
        public void setTransferDate(LocalDate transferDate) { this.transferDate = transferDate; }
        public StudentStatus getStatus() { return status; }
        public void setStatus(StudentStatus status) { this.status = status; }
        public String getParentName() { return parentName; }
        public void setParentName(String parentName) { this.parentName = parentName; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    }

    public static class StudentResponse {
        /** Only on the single-child endpoint. */
        private com.mgps.student.dto.StudentDetailsDto details;
        private java.util.List<Sibling> siblings;
        public com.mgps.student.dto.StudentDetailsDto getDetails() { return details; }
        public void setDetails(com.mgps.student.dto.StudentDetailsDto details) { this.details = details; }
        public java.util.List<Sibling> getSiblings() { return siblings; }
        public void setSiblings(java.util.List<Sibling> siblings) { this.siblings = siblings; }
        private UUID studentId;
        private UUID schoolId;
        private String admissionNumber;
        private String firstName;
        private String lastName;
        private LocalDate dateOfBirth;
        private Gender gender;
        private String email;
        private String phone;
        private String address;
        private String parentName;
        private String parentPhone;
        private String medicalInfo;
        private String photoUrl;
        private UUID academicYearId;
        private UUID classId;
        private UUID sectionId;
        private String className;
        private String sectionName;
        private LocalDate admissionDate;
        private LocalDate transferDate;
        private StudentStatus status;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public String getAdmissionNumber() { return admissionNumber; }
        public void setAdmissionNumber(String admissionNumber) { this.admissionNumber = admissionNumber; }
        public String getFirstName() { return firstName; }
        public void setFirstName(String firstName) { this.firstName = firstName; }
        public String getLastName() { return lastName; }
        public void setLastName(String lastName) { this.lastName = lastName; }
        public LocalDate getDateOfBirth() { return dateOfBirth; }
        public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
        public Gender getGender() { return gender; }
        public void setGender(Gender gender) { this.gender = gender; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPhone() { return phone; }
        public void setPhone(String phone) { this.phone = phone; }
        public String getAddress() { return address; }
        public void setAddress(String address) { this.address = address; }
        public String getParentName() { return parentName; }
        public void setParentName(String parentName) { this.parentName = parentName; }
        public String getParentPhone() { return parentPhone; }
        public void setParentPhone(String parentPhone) { this.parentPhone = parentPhone; }
        public String getMedicalInfo() { return medicalInfo; }
        public void setMedicalInfo(String medicalInfo) { this.medicalInfo = medicalInfo; }
        public String getPhotoUrl() { return photoUrl; }
        public void setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; }
        public UUID getAcademicYearId() { return academicYearId; }
        public void setAcademicYearId(UUID academicYearId) { this.academicYearId = academicYearId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getSectionId() { return sectionId; }
        public void setSectionId(UUID sectionId) { this.sectionId = sectionId; }
        public String getClassName() { return className; }
        public void setClassName(String className) { this.className = className; }
        public String getSectionName() { return sectionName; }
        public void setSectionName(String sectionName) { this.sectionName = sectionName; }
        public LocalDate getAdmissionDate() { return admissionDate; }
        public void setAdmissionDate(LocalDate admissionDate) { this.admissionDate = admissionDate; }
        public LocalDate getTransferDate() { return transferDate; }
        public void setTransferDate(LocalDate transferDate) { this.transferDate = transferDate; }
        public StudentStatus getStatus() { return status; }
        public void setStatus(StudentStatus status) { this.status = status; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public LocalDateTime getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    }

    /** One student's mark in a class-wise attendance submission. */
    public static class ClassAttendanceEntry {
        private UUID studentId;
        private AttendanceStatus status;
        private String remarks;

        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public AttendanceStatus getStatus() { return status; }
        public void setStatus(AttendanceStatus status) { this.status = status; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        private String absenceReason;
        private java.time.LocalTime arrivedAt;
        public String getAbsenceReason() { return absenceReason; }
        public void setAbsenceReason(String absenceReason) { this.absenceReason = absenceReason; }
        public java.time.LocalTime getArrivedAt() { return arrivedAt; }
        public void setArrivedAt(java.time.LocalTime arrivedAt) { this.arrivedAt = arrivedAt; }
    }

    /** Marks attendance for many students of one class on one day. */
    public static class ClassAttendanceRequest {
        private UUID schoolId;
        private UUID classId;
        private LocalDate attendanceDate;
        private List<ClassAttendanceEntry> entries;

        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public LocalDate getAttendanceDate() { return attendanceDate; }
        public void setAttendanceDate(LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
        public List<ClassAttendanceEntry> getEntries() { return entries; }
        public void setEntries(List<ClassAttendanceEntry> entries) { this.entries = entries; }
    }

    /** One row of a class attendance register; status is null when not yet marked. */
    public static class ClassAttendanceRow {
        private UUID studentId;
        private String admissionNumber;
        private String studentName;
        private String sectionName;
        private AttendanceStatus status;
        private String remarks;

        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public String getAdmissionNumber() { return admissionNumber; }
        public void setAdmissionNumber(String admissionNumber) { this.admissionNumber = admissionNumber; }
        public String getStudentName() { return studentName; }
        public void setStudentName(String studentName) { this.studentName = studentName; }
        public String getSectionName() { return sectionName; }
        public void setSectionName(String sectionName) { this.sectionName = sectionName; }
        public AttendanceStatus getStatus() { return status; }
        public void setStatus(AttendanceStatus status) { this.status = status; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        private String absenceReason;
        private java.time.LocalTime arrivedAt;
        public String getAbsenceReason() { return absenceReason; }
        public void setAbsenceReason(String absenceReason) { this.absenceReason = absenceReason; }
        public java.time.LocalTime getArrivedAt() { return arrivedAt; }
        public void setArrivedAt(java.time.LocalTime arrivedAt) { this.arrivedAt = arrivedAt; }
        private String markedByName;
        private java.time.LocalDateTime markedAt;
        private java.time.LocalDateTime parentContactedAt;
        /** The parents' app notice about this absence or late arrival has gone out. */
        private boolean parentNotified;
        /** The mark was changed after it was first saved (see the child's history). */
        private boolean changed;
        /** Leave the parent asked for on this day, pending or approved (#84). */
        private com.mgps.student.leave.LeaveService.LeaveBrief leave;
        public com.mgps.student.leave.LeaveService.LeaveBrief getLeave() { return leave; }
        public void setLeave(com.mgps.student.leave.LeaveService.LeaveBrief leave) { this.leave = leave; }
        public String getMarkedByName() { return markedByName; }
        public void setMarkedByName(String markedByName) { this.markedByName = markedByName; }
        public java.time.LocalDateTime getMarkedAt() { return markedAt; }
        public void setMarkedAt(java.time.LocalDateTime markedAt) { this.markedAt = markedAt; }
        public java.time.LocalDateTime getParentContactedAt() { return parentContactedAt; }
        public void setParentContactedAt(java.time.LocalDateTime parentContactedAt) { this.parentContactedAt = parentContactedAt; }
        public boolean isParentNotified() { return parentNotified; }
        public void setParentNotified(boolean parentNotified) { this.parentNotified = parentNotified; }
        public boolean isChanged() { return changed; }
        public void setChanged(boolean changed) { this.changed = changed; }
    }

    /** The attendance register of one class for one day, with counts. */
    public static class ClassAttendanceSheet {
        private UUID classId;
        private LocalDate attendanceDate;
        private List<ClassAttendanceRow> rows;
        private int presentCount;
        private int absentCount;
        private int leaveCount;
        private int unmarkedCount;
        /** True when the school calendar says the school is closed that day (weekly off, holiday or break). */
        private boolean closed;
        private String closedReason;
        private int lateCount;
        private int halfDayCount;
        /** Last day teachers can change this register. */
        private LocalDate editableUntil;
        /** Teachers can still change it today. */
        private boolean editable;
        /** The caller is the principal / admin, who can correct a locked day with a reason. */
        private boolean canCorrect;
        /** When parents of absent / late children get the app notice (HH:mm, school time). */
        private String noticeTime;
        public int getLateCount() { return lateCount; }
        public void setLateCount(int lateCount) { this.lateCount = lateCount; }
        public int getHalfDayCount() { return halfDayCount; }
        public void setHalfDayCount(int halfDayCount) { this.halfDayCount = halfDayCount; }
        public LocalDate getEditableUntil() { return editableUntil; }
        public void setEditableUntil(LocalDate editableUntil) { this.editableUntil = editableUntil; }
        public boolean isEditable() { return editable; }
        public void setEditable(boolean editable) { this.editable = editable; }
        public boolean isCanCorrect() { return canCorrect; }
        public void setCanCorrect(boolean canCorrect) { this.canCorrect = canCorrect; }
        public String getNoticeTime() { return noticeTime; }
        public void setNoticeTime(String noticeTime) { this.noticeTime = noticeTime; }

        public boolean isClosed() { return closed; }
        public void setClosed(boolean closed) { this.closed = closed; }
        public String getClosedReason() { return closedReason; }
        public void setClosedReason(String closedReason) { this.closedReason = closedReason; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public LocalDate getAttendanceDate() { return attendanceDate; }
        public void setAttendanceDate(LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
        public List<ClassAttendanceRow> getRows() { return rows; }
        public void setRows(List<ClassAttendanceRow> rows) { this.rows = rows; }
        public int getPresentCount() { return presentCount; }
        public void setPresentCount(int presentCount) { this.presentCount = presentCount; }
        public int getAbsentCount() { return absentCount; }
        public void setAbsentCount(int absentCount) { this.absentCount = absentCount; }
        public int getLeaveCount() { return leaveCount; }
        public void setLeaveCount(int leaveCount) { this.leaveCount = leaveCount; }
        public int getUnmarkedCount() { return unmarkedCount; }
        public void setUnmarkedCount(int unmarkedCount) { this.unmarkedCount = unmarkedCount; }
    }

    /** Another child in the school sharing a guardian's phone number. */
    public record Sibling(UUID studentId, String name, String className, String admissionNumber, String status) {}
}
