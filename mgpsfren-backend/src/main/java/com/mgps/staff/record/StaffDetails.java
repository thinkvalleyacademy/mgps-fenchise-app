package com.mgps.staff.record;

import com.mgps.common.crypto.EncryptedStringConverter;
import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/** A staff member's record beyond staff_members. Personal values are encrypted at rest. */
@Entity
@Table(name = "staff_details")
public class StaffDetails {

    @Id
    @Column(name = "staff_id")
    private UUID staffId;

    @Column(length = 10)
    private String gender;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "blood_group", columnDefinition = "TEXT")
    private String bloodGroup;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_name", columnDefinition = "TEXT")
    private String emergencyName;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_phone", columnDefinition = "TEXT")
    private String emergencyPhone;

    @Column(name = "emergency_relation", length = 30)
    private String emergencyRelation;

    @Column(name = "id_type", length = 20)
    private String idType;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "id_number", columnDefinition = "TEXT")
    private String idNumber;

    /** Comma-separated subject ids. */
    @Column(name = "subject_ids", columnDefinition = "TEXT")
    private String subjectIds;

    /** The portal login that belongs to this person, when linked explicitly. */
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public StaffDetails() { }
    public StaffDetails(UUID staffId) { this.staffId = staffId; }

    public UUID getStaffId() { return staffId; }
    public String getGender() { return gender; }
    public void setGender(String v) { gender = v; }
    public String getBloodGroup() { return bloodGroup; }
    public void setBloodGroup(String v) { bloodGroup = v; }
    public String getEmergencyName() { return emergencyName; }
    public void setEmergencyName(String v) { emergencyName = v; }
    public String getEmergencyPhone() { return emergencyPhone; }
    public void setEmergencyPhone(String v) { emergencyPhone = v; }
    public String getEmergencyRelation() { return emergencyRelation; }
    public void setEmergencyRelation(String v) { emergencyRelation = v; }
    public String getIdType() { return idType; }
    public void setIdType(String v) { idType = v; }
    public String getIdNumber() { return idNumber; }
    public void setIdNumber(String v) { idNumber = v; }
    public String getSubjectIds() { return subjectIds; }
    public void setSubjectIds(String v) { subjectIds = v; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID v) { userId = v; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime v) { updatedAt = v; }
}
