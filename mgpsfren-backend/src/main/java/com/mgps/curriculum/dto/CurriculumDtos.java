package com.mgps.curriculum.dto;

import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.entity.DayPlanStatus;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CurriculumDtos {
    private CurriculumDtos() {
    }

    // ---- Library ----

    public record LibraryCalendarWeek(int weekNo, String month, String phase, String theme, String title, int gapWeeksBefore) {
    }

    public record LibrarySummary(List<LibraryCalendarWeek> calendar, Map<CurriculumTrack, List<Integer>> contentWeeks) {
    }

    public record ClassTrack(UUID classId, CurriculumTrack track) {
    }

    /**
     * Copy the built-in curriculum into a school's academic year.
     *
     * @param firstMonday Monday of teaching week 1; later weeks follow the library calendar's breaks
     * @param classes     which track each class follows (Playgroup and Nursery both map to PLAY_NURSERY)
     */
    public record LoadLibraryRequest(UUID schoolId, UUID academicYearId, LocalDate firstMonday, List<ClassTrack> classes) {
    }

    public record LoadLibraryResult(int weeksCreated, int classWeeksCreated, int dayPlansCreated,
                                    int dayPlansFilled, int dayPlansSkippedCustomized) {
    }

    // ---- Read models ----

    public record WeekSummary(UUID id, int weekNo, String monthName, LocalDate startDate, LocalDate endDate,
                              String theme, String title, int dayPlans, int completedDayPlans) {
    }

    public record PeriodView(UUID id, int periodNo, String subject, String learningDomain, String topic,
                             String objective, String materials, List<String> activitySteps, String assessment,
                             String videoUrl, Integer durationMinutes, boolean done) {
    }

    public record DayPlanView(UUID id, UUID classId, DayOfWeek dayOfWeek, LocalDate planDate, String title,
                              String homeConnection, String teacherNote, DayPlanStatus status, boolean customized,
                              UUID completedBy, LocalDateTime completedAt, List<PeriodView> periods) {
    }

    public record ClassWeekView(UUID id, UUID classId, CurriculumTrack track, String learningOutcome,
                                List<String> assessmentChecklist, String classNote, List<DayPlanView> days) {
    }

    public record WeekDetail(WeekSummary week, List<ClassWeekView> classes) {
    }

    /** A teacher's "Today" screen: the day plan plus its week context. */
    public record DayDetail(WeekSummary week, String learningOutcome, List<String> assessmentChecklist,
                            String classNote, DayPlanView day) {
    }

    /** Read-only view for parents: no teacher notes, no internal assessment detail. */
    public record ParentDay(DayOfWeek dayOfWeek, LocalDate planDate, String title, List<String> topics,
                            String homeConnection, DayPlanStatus status) {
    }

    public record ParentWeekSummary(int weekNo, String monthName, LocalDate startDate, String theme, String title,
                                    String learningOutcome, List<ParentDay> days) {
    }

    // ---- Edits ----

    public record UpdateWeekRequest(String theme, String title) {
    }

    public record ShiftWeeksRequest(int weeks) {
    }

    public record UpdateClassWeekRequest(String learningOutcome, List<String> assessmentChecklist, String classNote) {
    }

    public record UpdateDayPlanRequest(String title, String homeConnection, String teacherNote) {
    }

    public record PeriodRequest(String subject, String learningDomain, String topic, String objective,
                                String materials, List<String> activitySteps, String assessment, String videoUrl,
                                Integer durationMinutes) {
    }

    public record DoneRequest(boolean done) {
    }

    public record CompleteDayRequest(boolean completed, String teacherNote) {
    }
}
