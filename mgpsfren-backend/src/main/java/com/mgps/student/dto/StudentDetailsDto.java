package com.mgps.student.dto;

/** The extended child record, as sent and returned by the API. Null means "not sent / unchanged". */
public record StudentDetailsDto(
        String parentRelation,
        String guardian2Name,
        String guardian2Phone,
        String guardian2Relation,
        String emergencyName,
        String emergencyPhone,
        String emergencyRelation,
        String pickupPeople,
        String bloodGroup,
        String allergies,
        String immunisationStatus,
        String immunisationNotes,
        String previousSchool,
        String transportMode,
        String transportRoute) {
}
