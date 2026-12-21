package com.mgps.student.contacts;

import java.time.LocalDateTime;
import java.util.UUID;

public final class ContactDtos {
    private ContactDtos() {
    }

    /** Emergency contact, second guardian and the people allowed to collect the child (one per line). */
    public record Contacts(String emergencyName, String emergencyPhone, String emergencyRelation,
                           String guardian2Name, String guardian2Phone, String guardian2Relation,
                           String pickupPeople) {
    }

    public record ChangeRequestBody(Contacts contacts, String note) {
    }

    public record RequestView(UUID requestId, UUID studentId, String studentName, String admissionNumber,
                              String className, String requestedByName, String parentNote, String status,
                              Contacts current, Contacts proposed, String decidedByName, LocalDateTime decidedAt,
                              String decisionNote, LocalDateTime createdAt) {
    }

    /** What a parent sees for one child: the record on file and their latest request. */
    public record ParentView(UUID studentId, String studentName, Contacts onFile, RequestView latest) {
    }

    public record Decision(String note) {
    }
}
