package com.mgps.student.entity;

import com.mgps.student.dto.StudentDetailsDto;
import com.mgps.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** Everything about a child beyond the core admission row. One row per child. */
@Entity
@Table(name = "student_details")
public class StudentDetails {

    @Id
    @Column(name = "student_id")
    private UUID studentId;

    @Column(name = "parent_relation", length = 30)
    private String parentRelation;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "guardian2_name", columnDefinition = "TEXT")
    private String guardian2Name;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "guardian2_phone", columnDefinition = "TEXT")
    private String guardian2Phone;

    @Column(name = "guardian2_relation", length = 30)
    private String guardian2Relation;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_name", columnDefinition = "TEXT")
    private String emergencyName;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "emergency_phone", columnDefinition = "TEXT")
    private String emergencyPhone;

    @Column(name = "emergency_relation", length = 30)
    private String emergencyRelation;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "pickup_people", columnDefinition = "TEXT")
    private String pickupPeople;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "blood_group", columnDefinition = "TEXT")
    private String bloodGroup;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "allergies", columnDefinition = "TEXT")
    private String allergies;

    @Column(name = "immunisation_status", length = 20)
    private String immunisationStatus;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "immunisation_notes", columnDefinition = "TEXT")
    private String immunisationNotes;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "previous_school", columnDefinition = "TEXT")
    private String previousSchool;

    @Column(name = "transport_mode", length = 20)
    private String transportMode;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "transport_route", columnDefinition = "TEXT")
    private String transportRoute;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public StudentDetails() { }

    public StudentDetails(UUID studentId) { this.studentId = studentId; }

    public UUID getStudentId() { return studentId; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getParentRelation() { return parentRelation; }
    public void setParentRelation(String v) { this.parentRelation = v; }
    public String getGuardian2Name() { return guardian2Name; }
    public void setGuardian2Name(String v) { this.guardian2Name = v; }
    public String getGuardian2Phone() { return guardian2Phone; }
    public void setGuardian2Phone(String v) { this.guardian2Phone = v; }
    public String getGuardian2Relation() { return guardian2Relation; }
    public void setGuardian2Relation(String v) { this.guardian2Relation = v; }
    public String getEmergencyName() { return emergencyName; }
    public void setEmergencyName(String v) { this.emergencyName = v; }
    public String getEmergencyPhone() { return emergencyPhone; }
    public void setEmergencyPhone(String v) { this.emergencyPhone = v; }
    public String getEmergencyRelation() { return emergencyRelation; }
    public void setEmergencyRelation(String v) { this.emergencyRelation = v; }
    public String getPickupPeople() { return pickupPeople; }
    public void setPickupPeople(String v) { this.pickupPeople = v; }
    public String getBloodGroup() { return bloodGroup; }
    public void setBloodGroup(String v) { this.bloodGroup = v; }
    public String getAllergies() { return allergies; }
    public void setAllergies(String v) { this.allergies = v; }
    public String getImmunisationStatus() { return immunisationStatus; }
    public void setImmunisationStatus(String v) { this.immunisationStatus = v; }
    public String getImmunisationNotes() { return immunisationNotes; }
    public void setImmunisationNotes(String v) { this.immunisationNotes = v; }
    public String getPreviousSchool() { return previousSchool; }
    public void setPreviousSchool(String v) { this.previousSchool = v; }
    public String getTransportMode() { return transportMode; }
    public void setTransportMode(String v) { this.transportMode = v; }
    public String getTransportRoute() { return transportRoute; }
    public void setTransportRoute(String v) { this.transportRoute = v; }

    private static String clean(String v) {
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }

    /** Copies the fields that were sent. Blank clears a field; a masked phone sent back unchanged is ignored. */
    public void apply(StudentDetailsDto d) {
        if (d == null) return;
        if (d.parentRelation() != null) this.parentRelation = clean(d.parentRelation());
        if (d.guardian2Name() != null) this.guardian2Name = clean(d.guardian2Name());
        if (d.guardian2Phone() != null && !com.mgps.privacy.PersonalData.isMasked(d.guardian2Phone())) this.guardian2Phone = clean(d.guardian2Phone());
        if (d.guardian2Relation() != null) this.guardian2Relation = clean(d.guardian2Relation());
        if (d.emergencyName() != null) this.emergencyName = clean(d.emergencyName());
        if (d.emergencyPhone() != null && !com.mgps.privacy.PersonalData.isMasked(d.emergencyPhone())) this.emergencyPhone = clean(d.emergencyPhone());
        if (d.emergencyRelation() != null) this.emergencyRelation = clean(d.emergencyRelation());
        if (d.pickupPeople() != null) this.pickupPeople = clean(d.pickupPeople());
        if (d.bloodGroup() != null) this.bloodGroup = clean(d.bloodGroup());
        if (d.allergies() != null) this.allergies = clean(d.allergies());
        if (d.immunisationStatus() != null) this.immunisationStatus = clean(d.immunisationStatus());
        if (d.immunisationNotes() != null) this.immunisationNotes = clean(d.immunisationNotes());
        if (d.previousSchool() != null) this.previousSchool = clean(d.previousSchool());
        if (d.transportMode() != null) this.transportMode = clean(d.transportMode());
        if (d.transportRoute() != null) this.transportRoute = clean(d.transportRoute());
        this.updatedAt = LocalDateTime.now();
    }

    /** For screens: phones masked to the last four digits. */
    public StudentDetailsDto toDto() {
        return new StudentDetailsDto(
            parentRelation,
            guardian2Name,
            com.mgps.privacy.PersonalData.maskPhone(guardian2Phone),
            guardian2Relation,
            emergencyName,
            com.mgps.privacy.PersonalData.maskPhone(emergencyPhone),
            emergencyRelation,
            pickupPeople,
            bloodGroup,
            allergies,
            immunisationStatus,
            immunisationNotes,
            previousSchool,
            transportMode,
            transportRoute);
    }
}
