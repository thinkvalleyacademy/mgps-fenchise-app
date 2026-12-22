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

    /** @param releaseVersion head-office release this branch loads from (0 = built-in curriculum) */
    public record LibrarySummary(List<LibraryCalendarWeek> calendar, Map<CurriculumTrack, List<Integer>> contentWeeks,
                                 int releaseVersion, String releaseTitle) {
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

    /** @param dayPlansKept days already marked complete, kept as taught */
    public record LoadLibraryResult(int weeksCreated, int classWeeksCreated, int dayPlansCreated,
                                    int dayPlansFilled, int dayPlansKept, int releaseVersion, String releaseTitle) {
    }

    // ---- Read models ----

    public record WeekSummary(UUID id, int weekNo, String monthName, LocalDate startDate, LocalDate endDate,
                              String theme, String title, int dayPlans, int completedDayPlans,
                              /** Kept from parents by the school (#60). */
                              boolean hiddenFromParents) {
    }

    /** Which head-office release this session was loaded from, and the newest one pushed to the branch (#60). */
    public record CurriculumVersion(Integer appliedVersion, LocalDateTime appliedAt, int availableVersion, String availableTitle,
                                    boolean updateAvailable) {
    }

    public record ParentVisibilityRequest(boolean hidden) {
    }

    public record PeriodView(UUID id, int periodNo, String subject, String learningDomain, String topic,
                             String objective, String materials, List<String> activitySteps, String assessment,
                             String videoUrl, Integer durationMinutes, boolean done, boolean mandated) {
    }

    public record DayPlanView(UUID id, UUID classId, DayOfWeek dayOfWeek, LocalDate planDate, String title,
                              String homeConnection, String teacherNote, DayPlanStatus status, boolean customized,
                              UUID completedBy, LocalDateTime completedAt, List<PeriodView> periods,
                              String closedReason) {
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
                            String homeConnection, DayPlanStatus status, String closedReason) {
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

    // ---- Head office ----

    public record TemplateWeekRef(int weekNo, String month, String phase, String theme, String title,
                                  int gapWeeksBefore, Map<CurriculumTrack, Boolean> written) {
    }

    public record TemplateOverview(List<TemplateWeekRef> weeks, java.time.LocalDateTime draftUpdatedAt,
                                   String draftUpdatedBy, boolean draftChanged, Integer latestVersion) {
    }

    public record TemplatePeriod(int periodNo, String subject, String learningDomain, String topic, String objective,
                                 String materials, List<String> steps, String assessment, Integer durationMinutes) {
    }

    public record TemplateDay(DayOfWeek day, String title, String homeConnection, List<TemplatePeriod> periods) {
    }

    public record TemplateWeek(CurriculumTrack track, int weekNo, String month, String theme, String title,
                               String learningOutcome, List<String> assessmentChecklist, String trackNote,
                               List<TemplateDay> days) {
    }

    public record UpdateTemplateWeekRequest(String theme, String title, String learningOutcome,
                                            List<String> assessmentChecklist, String trackNote) {
    }

    public record UpdateTemplateDayRequest(String title, String homeConnection) {
    }

    public record PublishRequest(String title, String notes) {
    }

    public record ReleaseView(int version, String title, String notes, java.time.LocalDateTime publishedAt,
                              String publishedBy, int branches) {
    }

    public record PushRequest(List<UUID> schoolIds) {
    }

    public record PushResult(UUID schoolId, String schoolName, boolean ok, String message, int daysUpdated, int daysKept) {
    }

    /** One branch's curriculum health for head office. */
    public record BranchCompliance(UUID schoolId, String schoolName, String city, String sessionName,
                                   Integer appliedVersion, java.time.LocalDateTime appliedAt,
                                   Integer pushedVersion, java.time.LocalDateTime pushedAt, boolean lastPushFailed,
                                   String lastPushMessage, int classesTotal, int classesWithPlan,
                                   int daysDue, int daysCompleted, int localPeriods,
                                   java.time.LocalDateTime lastCompletedAt, String error) {
    }

    /** Figures computed inside one branch's database. */
    public record BranchCurriculumStats(String sessionName, Integer appliedVersion, java.time.LocalDateTime appliedAt,
                                        int classesTotal, int classesWithPlan, int daysDue, int daysCompleted,
                                        int localPeriods, java.time.LocalDateTime lastCompletedAt) {
    }
}
