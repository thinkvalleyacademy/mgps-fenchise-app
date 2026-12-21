package com.mgps.curriculum.service;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.curriculum.dto.CurriculumDtos.*;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.library.CurriculumReleaseStore;
import com.mgps.curriculum.library.CurriculumReleaseStore.PushRecord;
import com.mgps.curriculum.library.CurriculumReleaseStore.ReleaseInfo;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.LibraryDay;
import com.mgps.curriculum.library.LibraryModels.LibraryPeriod;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;
import com.mgps.curriculum.library.TemplateContent;
import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.user.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * Head office's side of the curriculum: edit one draft, publish it as numbered releases, push a
 * release to chosen branches, and see each branch's adoption and progress.
 *
 * <p>Runs in the master database; each push and each branch's figures run inside that branch's
 * own database.
 */
@Service
public class HeadOfficeCurriculumService {

    private static final Logger log = LoggerFactory.getLogger(HeadOfficeCurriculumService.class);

    private final CurriculumReleaseStore store;
    private final CurriculumService curriculumService;
    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenants;
    private final ActivityLogService activityLog;

    public HeadOfficeCurriculumService(CurriculumReleaseStore store, CurriculumService curriculumService,
                                       SchoolRepository schoolRepository, TenantExecutionService tenants,
                                       ActivityLogService activityLog) {
        this.store = store;
        this.curriculumService = curriculumService;
        this.schoolRepository = schoolRepository;
        this.tenants = tenants;
        this.activityLog = activityLog;
    }

    // ---------------------------------------------------------------- draft: read

    public TemplateOverview overview() {
        TemplateContent draft = store.draft();
        List<TemplateWeekRef> weeks = draft.calendar().stream()
            .map(w -> {
                Map<CurriculumTrack, Boolean> written = new EnumMap<>(CurriculumTrack.class);
                for (CurriculumTrack track : CurriculumTrack.values()) {
                    written.put(track, draft.week(track, w.weekNo()).map(t -> t.days() != null && !t.days().isEmpty()).orElse(false));
                }
                return new TemplateWeekRef(w.weekNo(), w.month(), w.phase(), w.theme(), w.title(), w.gapWeeksBefore(), written);
            })
            .toList();
        var info = store.draftInfo();
        return new TemplateOverview(weeks, info.updatedAt(), info.updatedBy(), info.changedSincePublish(),
            store.latestRelease().map(ReleaseInfo::version).orElse(null));
    }

    public TemplateWeek week(CurriculumTrack track, int weekNo) {
        TemplateContent draft = store.draft();
        CalendarWeek calendarWeek = calendarWeek(draft, weekNo);
        TrackWeek trackWeek = draft.week(track, weekNo).orElse(emptyWeek(weekNo, calendarWeek.title()));
        Map<DayOfWeek, LibraryDay> byDay = new EnumMap<>(DayOfWeek.class);
        if (trackWeek.days() != null) {
            trackWeek.days().forEach(d -> byDay.putIfAbsent(d.day(), d));
        }
        List<TemplateDay> days = CurriculumService.SCHOOL_DAYS.stream()
            .map(d -> {
                LibraryDay day = byDay.get(d);
                List<TemplatePeriod> periods = day == null || day.periods() == null ? List.of() : day.periods().stream()
                    .sorted(Comparator.comparingInt(LibraryPeriod::periodNo))
                    .map(p -> new TemplatePeriod(p.periodNo(), p.subject(), p.learningDomain(), p.topic(), p.objective(),
                        p.materials(), p.steps() == null ? List.of() : p.steps(), p.assessment(), p.durationMinutes()))
                    .toList();
                return new TemplateDay(d, day == null ? null : day.title(), day == null ? null : day.homeConnection(), periods);
            })
            .toList();
        return new TemplateWeek(track, weekNo, calendarWeek.month(), calendarWeek.theme(), calendarWeek.title(),
            trackWeek.learningOutcome(), trackWeek.assessmentChecklist() == null ? List.of() : trackWeek.assessmentChecklist(),
            trackWeek.trackNote(), days);
    }

    // ---------------------------------------------------------------- draft: edit

    public TemplateWeek updateWeek(CurriculumTrack track, int weekNo, UpdateTemplateWeekRequest request) {
        if (request.theme() != null && request.theme().isBlank()) {
            throw new BusinessLogicException("The theme can't be empty");
        }
        TemplateContent draft = store.draft();
        calendarWeek(draft, weekNo);
        List<CalendarWeek> calendar = draft.calendar().stream()
            .map(w -> w.weekNo() != weekNo ? w : new CalendarWeek(w.weekNo(), w.month(), w.phase(),
                request.theme() != null ? request.theme().trim() : w.theme(),
                request.title() != null ? blankToNull(request.title()) : w.title(),
                w.gapWeeksBefore()))
            .toList();
        TemplateContent updated = withTrackWeek(new TemplateContent(calendar, draft.tracks()), track, weekNo,
            w -> new TrackWeek(w.weekNo(), w.title(),
                request.learningOutcome() != null ? blankToNull(request.learningOutcome()) : w.learningOutcome(),
                request.assessmentChecklist() != null ? clean(request.assessmentChecklist()) : w.assessmentChecklist(),
                request.trackNote() != null ? blankToNull(request.trackNote()) : w.trackNote(),
                w.days()));
        store.saveDraft(updated, actorName());
        return week(track, weekNo);
    }

    public TemplateWeek updateDay(CurriculumTrack track, int weekNo, DayOfWeek day, UpdateTemplateDayRequest request) {
        assertSchoolDay(day);
        store.saveDraft(withDay(track, weekNo, day, d -> new LibraryDay(d.day(),
            request.title() != null ? blankToNull(request.title()) : d.title(),
            request.homeConnection() != null ? blankToNull(request.homeConnection()) : d.homeConnection(),
            d.periods())), actorName());
        return week(track, weekNo);
    }

    public TemplateWeek savePeriod(CurriculumTrack track, int weekNo, DayOfWeek day, int periodNo, PeriodRequest request) {
        assertSchoolDay(day);
        if (periodNo < 1 || periodNo > 12) {
            throw new BusinessLogicException("periodNo must be between 1 and 12");
        }
        if (isBlank(request.subject()) || isBlank(request.topic())) {
            throw new BusinessLogicException("subject and topic are required");
        }
        LibraryPeriod period = new LibraryPeriod(periodNo, request.subject().trim(), blankToNull(request.learningDomain()),
            request.topic().trim(), blankToNull(request.objective()), blankToNull(request.materials()),
            clean(request.activitySteps()), blankToNull(request.assessment()), request.durationMinutes());
        store.saveDraft(withDay(track, weekNo, day, d -> {
            List<LibraryPeriod> periods = new ArrayList<>(d.periods() == null ? List.of() : d.periods());
            periods.removeIf(p -> p.periodNo() == periodNo);
            periods.add(period);
            periods.sort(Comparator.comparingInt(LibraryPeriod::periodNo));
            return new LibraryDay(d.day(), d.title(), d.homeConnection(), periods);
        }), actorName());
        return week(track, weekNo);
    }

    public TemplateWeek deletePeriod(CurriculumTrack track, int weekNo, DayOfWeek day, int periodNo) {
        assertSchoolDay(day);
        store.saveDraft(withDay(track, weekNo, day, d -> {
            List<LibraryPeriod> periods = new ArrayList<>(d.periods() == null ? List.of() : d.periods());
            if (!periods.removeIf(p -> p.periodNo() == periodNo)) {
                throw new ResourceNotFoundException("Period not found");
            }
            return new LibraryDay(d.day(), d.title(), d.homeConnection(), periods);
        }), actorName());
        return week(track, weekNo);
    }

    public TemplateOverview resetDraft() {
        store.resetDraft(actorName());
        activityLog.recordByCurrentUser(null, "CURRICULUM_DRAFT_RESET", "CURRICULUM", null, Map.of());
        return overview();
    }

    // ---------------------------------------------------------------- releases

    public ReleaseView publish(PublishRequest request) {
        if (request == null || isBlank(request.title())) {
            throw new BusinessLogicException("Give the release a short title, for example \"Term 2 update\"");
        }
        Optional<ReleaseInfo> latest = store.latestRelease();
        if (latest.isPresent() && !store.draftInfo().changedSincePublish()) {
            throw new BusinessLogicException("Nothing has changed since version " + latest.get().version() + ".");
        }
        ReleaseInfo info = store.publish(request.title().trim(), blankToNull(request.notes()), actorName());
        activityLog.recordByCurrentUser(null, "CURRICULUM_PUBLISHED", "CURRICULUM_RELEASE", null,
            Map.of("version", info.version(), "title", info.title()));
        return new ReleaseView(info.version(), info.title(), info.notes(), info.publishedAt(), info.publishedBy(), 0);
    }

    public List<ReleaseView> releases() {
        Map<Integer, Integer> branches = store.branchesPerRelease();
        return store.releases().stream()
            .map(r -> new ReleaseView(r.version(), r.title(), r.notes(), r.publishedAt(), r.publishedBy(),
                branches.getOrDefault(r.version(), 0)))
            .toList();
    }

    /**
     * Copy release {@code version} into each chosen branch's active session. Each branch is done on its own:
     * one failing doesn't stop the others, and every attempt is recorded.
     */
    public List<PushResult> push(int version, PushRequest request) {
        if (request == null || request.schoolIds() == null || request.schoolIds().isEmpty()) {
            throw new BusinessLogicException("Choose at least one branch");
        }
        TemplateContent content = store.release(version)
            .orElseThrow(() -> new ResourceNotFoundException("Release " + version + " not found"));
        String title = store.releaseInfo(version).map(ReleaseInfo::title).orElse("Release " + version);
        CurriculumService.VersionedSource source = new CurriculumService.VersionedSource(version, title, content);
        String actor = actorName();
        UUID actorId = actorId();
        Map<UUID, School> schools = new LinkedHashMap<>();
        tenants.inMaster(() -> schoolRepository.findAllById(request.schoolIds()).forEach(s -> schools.put(s.getId(), s)));

        List<PushResult> results = new ArrayList<>();
        for (UUID schoolId : request.schoolIds().stream().distinct().toList()) {
            School school = schools.get(schoolId);
            if (school == null) {
                results.add(new PushResult(schoolId, null, false, "Branch not found", 0, 0));
                continue;
            }
            try {
                LoadLibraryResult applied = tenants.inTenant(school, () -> curriculumService.applyRelease(schoolId, source, actorId));
                store.recordPush(version, schoolId, actor, true, null);
                results.add(new PushResult(schoolId, school.getName(), true, null, applied.dayPlansFilled(), applied.dayPlansKept()));
            } catch (RuntimeException ex) {
                String message = ex instanceof BusinessLogicException || ex instanceof ResourceNotFoundException
                    ? ex.getMessage() : "Could not update this branch";
                log.warn("Curriculum push v{} to school {} failed", version, schoolId, ex);
                store.recordPush(version, schoolId, actor, false, message);
                results.add(new PushResult(schoolId, school.getName(), false, message, 0, 0));
            }
        }
        activityLog.recordByCurrentUser(null, "CURRICULUM_PUSHED", "CURRICULUM_RELEASE", null, Map.of(
            "version", version,
            "branches", results.stream().filter(PushResult::ok).count(),
            "failed", results.stream().filter(r -> !r.ok()).count()));
        return results;
    }

    // ---------------------------------------------------------------- compliance

    public List<BranchCompliance> compliance() {
        LocalDate today = LocalDate.now();
        Map<UUID, PushRecord> pushes = store.lastPushBySchool();
        List<School> schools = tenants.inMaster(() -> schoolRepository.findAll().stream()
            .filter(s -> s.getStatus() != SchoolStatus.INACTIVE)
            .sorted(Comparator.comparing(School::getName, Comparator.nullsLast(String::compareToIgnoreCase)))
            .toList());
        List<BranchCompliance> rows = new ArrayList<>();
        for (School school : schools) {
            PushRecord push = pushes.get(school.getId());
            try {
                BranchCurriculumStats stats = tenants.inTenant(school, () -> curriculumService.branchStats(school.getId(), today));
                rows.add(new BranchCompliance(school.getId(), school.getName(), school.getCity(), stats.sessionName(),
                    stats.appliedVersion(), stats.appliedAt(),
                    push == null ? null : push.version(), push == null ? null : push.pushedAt(),
                    push != null && !push.ok(), push == null ? null : push.message(),
                    stats.classesTotal(), stats.classesWithPlan(), stats.daysDue(), stats.daysCompleted(),
                    stats.localPeriods(), stats.lastCompletedAt(), null));
            } catch (RuntimeException ex) {
                log.warn("Curriculum compliance for school {} failed", school.getId(), ex);
                rows.add(new BranchCompliance(school.getId(), school.getName(), school.getCity(), null, null, null,
                    push == null ? null : push.version(), push == null ? null : push.pushedAt(),
                    push != null && !push.ok(), push == null ? null : push.message(),
                    0, 0, 0, 0, 0, null, "Couldn't read this branch's curriculum"));
            }
        }
        return rows;
    }

    // ---------------------------------------------------------------- helpers

    private TemplateContent withDay(CurriculumTrack track, int weekNo, DayOfWeek day, UnaryOperator<LibraryDay> change) {
        TemplateContent draft = store.draft();
        return withTrackWeek(draft, track, weekNo, w -> {
            List<LibraryDay> days = new ArrayList<>(w.days() == null ? List.of() : w.days());
            LibraryDay current = days.stream().filter(d -> d.day() == day).findFirst()
                .orElse(new LibraryDay(day, null, null, List.of()));
            days.removeIf(d -> d.day() == day);
            days.add(change.apply(current));
            days.sort(Comparator.comparing(LibraryDay::day));
            return new TrackWeek(w.weekNo(), w.title(), w.learningOutcome(), w.assessmentChecklist(), w.trackNote(), days);
        });
    }

    private static TemplateContent withTrackWeek(TemplateContent draft, CurriculumTrack track, int weekNo,
                                                 UnaryOperator<TrackWeek> change) {
        CalendarWeek calendarWeek = calendarWeek(draft, weekNo);
        Map<CurriculumTrack, List<TrackWeek>> tracks = new EnumMap<>(CurriculumTrack.class);
        if (draft.tracks() != null) {
            tracks.putAll(draft.tracks());
        }
        List<TrackWeek> weeks = new ArrayList<>(tracks.getOrDefault(track, List.of()));
        TrackWeek current = weeks.stream().filter(w -> w.weekNo() == weekNo).findFirst()
            .orElse(emptyWeek(weekNo, calendarWeek.title()));
        weeks.removeIf(w -> w.weekNo() == weekNo);
        weeks.add(change.apply(current));
        weeks.sort(Comparator.comparingInt(TrackWeek::weekNo));
        tracks.put(track, List.copyOf(weeks));
        return new TemplateContent(draft.calendar(), tracks);
    }

    private static CalendarWeek calendarWeek(TemplateContent draft, int weekNo) {
        return draft.calendar().stream().filter(w -> w.weekNo() == weekNo).findFirst()
            .orElseThrow(() -> new ResourceNotFoundException("Week " + weekNo + " is not in the curriculum calendar"));
    }

    private static TrackWeek emptyWeek(int weekNo, String title) {
        return new TrackWeek(weekNo, title, null, List.of(), null, List.of());
    }

    private static void assertSchoolDay(DayOfWeek day) {
        if (!CurriculumService.SCHOOL_DAYS.contains(day)) {
            throw new BusinessLogicException("Lesson plans are for Monday to Friday");
        }
    }

    private static List<String> clean(List<String> lines) {
        return lines == null ? List.of() : lines.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static String actorName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? "Head office" : auth.getName();
    }

    private static UUID actorId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser user ? user.getUserId() : null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
