package com.mgps.dailylife;

import com.mgps.communication.dto.CommunicationDtos.Attachment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class DailyDtos {
    private DailyDtos() {
    }

    /** Meals: ALL, MOST, SOME, NONE. Mood: HAPPY, CALM, TIRED, UPSET, UNWELL. */
    public record DiaryInput(UUID studentId, String mood, String breakfast, String lunch, String snack,
                             LocalTime napFrom, LocalTime napTo, String napNote, BigDecimal temperature,
                             String medicine, String healthNote, String teacherNote) {
    }

    public record DiarySave(UUID classId, LocalDate date, List<DiaryInput> entries) {
    }

    public record DiaryView(UUID studentId, LocalDate date, String mood, String breakfast, String lunch, String snack,
                            LocalTime napFrom, LocalTime napTo, String napNote, BigDecimal temperature, String medicine,
                            String healthNote, String teacherNote, boolean hasPhoto, LocalDateTime updatedAt) {
    }

    public record SheetRow(UUID studentId, String studentName, String admissionNumber, String attendance, DiaryView diary) {
    }

    public record ClassSheet(UUID classId, String className, LocalDate date, String closedReason, int written, List<SheetRow> rows) {
    }

    public record PhotoUpload(String dataUrl) {
    }

    public record UpdateInput(UUID classId, LocalDate date, String title, String body, List<String> photos) {
    }

    public record UpdateView(UUID updateId, UUID classId, String className, LocalDate date, String title, String body,
                             List<UUID> photoIds, String createdByName, LocalDateTime createdAt, boolean canDelete) {
    }

    public record HomeworkInput(UUID classId, String title, String details, LocalDate assignedOn, LocalDate dueOn,
                                Attachment attachment, Boolean removeAttachment) {
    }

    public record HomeworkView(UUID homeworkId, UUID classId, String className, String title, String details,
                               LocalDate assignedOn, LocalDate dueOn, String attachmentName,
                               Boolean done, int doneCount, int classSize, boolean canEdit) {
    }

    public record PickupView(UUID logId, UUID studentId, String studentName, String className, LocalDateTime pickedAt,
                             String collectedBy, String relation, boolean authorised, String note, String recordedByName) {
    }

    public record DayView(UUID studentId, String studentName, String className, LocalDate date, boolean closed, String dayNote,
                          String attendance, DiaryView diary, List<UpdateView> updates, List<HomeworkView> homework,
                          List<PickupView> pickups) {
    }

    /** Someone allowed to collect the child: a parent, the second guardian, or a person on the pickup list. */
    public record ApprovedPerson(String name, String relation, String phone, String source) {
    }

    public record PickupInput(UUID studentId, String collectedBy, String relation, String note) {
    }

    public record PickupCard(UUID studentId, String studentName, String className, String admissionNumber, String attendance,
                             List<ApprovedPerson> approved, List<PickupView> today) {
    }

    public record ChildHit(UUID studentId, String studentName, String className, String admissionNumber, String attendance,
                           boolean collected) {
    }

    public record GateDay(LocalDate date, int present, int collected, int flagged, List<PickupView> logs, List<ChildHit> waiting) {
    }

    public record Options(boolean showHouses) {
    }
}
