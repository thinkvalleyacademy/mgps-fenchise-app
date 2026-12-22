package com.mgps.curriculum.service;

import com.mgps.access.AccessScopeService;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.curriculum.dto.CurriculumDtos.*;
import com.mgps.curriculum.entity.CurriculumClassWeek;
import com.mgps.curriculum.entity.CurriculumDayPlan;
import com.mgps.curriculum.entity.CurriculumPeriod;
import com.mgps.curriculum.entity.CurriculumReleaseApplied;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.entity.CurriculumWeek;
import com.mgps.curriculum.entity.DayPlanStatus;
import com.mgps.curriculum.library.CurriculumLibrary;
import com.mgps.curriculum.library.CurriculumReleaseStore;
import com.mgps.curriculum.library.CurriculumSource;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.LibraryDay;
import com.mgps.curriculum.library.LibraryModels.LibraryPeriod;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;
import com.mgps.curriculum.repository.CurriculumClassWeekRepository;
import com.mgps.curriculum.repository.CurriculumDayPlanRepository;
import com.mgps.curriculum.repository.CurriculumPeriodRepository;
import com.mgps.curriculum.repository.CurriculumReleaseAppliedRepository;
import com.mgps.curriculum.repository.CurriculumWeekRepository;
import com.mgps.tenant.TenantGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Daily class-wise curriculum: copying head office's curriculum into a school's year,
 * reading weeks and days, adding the school's own activities and marking days done.
 *
 * <p>Content that comes from head office (week themes, learning outcomes, day titles, home
 * connections and the periods themselves) is mandated: a branch can mark it done and add notes
 * and its own extra periods, but can't change or delete it. Head office changes it by publishing
 * a new release and pushing it to branches.
 */
@Service
@Transactional
public class CurriculumService {
    /** Every delete lands in the audit log (who, what, when). Optional so plain unit tests can build the service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.audit.ActivityLogService auditLog;

    private void auditDelete(java.util.UUID schoolId, String action, String entityType, java.util.UUID id, java.util.Map<String, ?> details) {
        if (auditLog == null) return;
        try {
            auditLog.recordByCurrentUser(schoolId, action, entityType, id, details);
        } catch (RuntimeException ignored) {
            // The delete itself has happened; a logging failure must not undo it.
        }
    }


    static final List<DayOfWeek> SCHOOL_DAYS = List.of(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY);

    private final CurriculumLibrary library;
    private final CurriculumWeekRepository weekRepository;
    private final CurriculumClassWeekRepository classWeekRepository;
    private final CurriculumDayPlanRepository dayPlanRepository;
    private final CurriculumPeriodRepository periodRepository;
    private final AcademicYearRepository academicYearRepository;
    private final AcademicClassRepository academicClassRepository;
    private final TenantGuard tenantGuard;

    /**
     * Narrows teachers to their assigned classes and parents to their children's classes.
     * Optional so plain unit tests can build the service without it; always present at runtime.
     */
    @Autowired(required = false)
    private AccessScopeService accessScope;

    /** Head office releases (master database). Optional so unit tests can run on the built-in library alone. */
    @Autowired(required = false)
    private CurriculumReleaseStore releaseStore;

    @Autowired(required = false)
    private CurriculumReleaseAppliedRepository appliedRepository;

    /** Holiday/term calendar, to label days the school is closed. */
    @Autowired(required = false)
    private com.mgps.calendar.SchoolCalendarService calendar;

    void setCalendar(com.mgps.calendar.SchoolCalendarService calendar) {
        this.calendar = calendar;
    }

    /** Why the school is closed on each of these days' dates (open days left out). */
    private Map<LocalDate, String> closedReasons(UUID schoolId, List<CurriculumDayPlan> days) {
        if (calendar == null || days.isEmpty()) {
            return Map.of();
        }
        LocalDate from = days.stream().map(CurriculumDayPlan::getPlanDate).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate to = days.stream().map(CurriculumDayPlan::getPlanDate).max(Comparator.naturalOrder()).orElseThrow();
        Map<LocalDate, String> reasons = new java.util.HashMap<>();
        calendar.closedDays(schoolId, from, to).forEach((date, info) -> reasons.put(date, info.reason()));
        return reasons;
    }

    public CurriculumService(CurriculumLibrary library,
                             CurriculumWeekRepository weekRepository,
                             CurriculumClassWeekRepository classWeekRepository,
                             CurriculumDayPlanRepository dayPlanRepository,
                             CurriculumPeriodRepository periodRepository,
                             AcademicYearRepository academicYearRepository,
                             AcademicClassRepository academicClassRepository,
                             TenantGuard tenantGuard) {
        this.library = library;
        this.weekRepository = weekRepository;
        this.classWeekRepository = classWeekRepository;
        this.dayPlanRepository = dayPlanRepository;
        this.periodRepository = periodRepository;
        this.academicYearRepository = academicYearRepository;
        this.academicClassRepository = academicClassRepository;
        this.tenantGuard = tenantGuard;
    }

    void setAccessScope(AccessScopeService accessScope) {
        this.accessScope = accessScope;
    }

    void setReleaseStore(CurriculumReleaseStore releaseStore) {
        this.releaseStore = releaseStore;
    }

    /** A curriculum to copy and its release number (0 = the built-in curriculum). */
    public record VersionedSource(int version, String title, CurriculumSource source) {
    }

    /** What this branch copies when it loads: the newest release head office pushed to it, else the built-in curriculum. */
    public VersionedSource sourceFor(UUID schoolId) {
        if (releaseStore != null && schoolId != null) {
            Optional<Integer> pushed = releaseStore.latestPushedVersion(schoolId);
            if (pushed.isPresent()) {
                int version = pushed.get();
                Optional<CurriculumSource> content = releaseStore.release(version).map(c -> (CurriculumSource) c);
                if (content.isPresent()) {
                    String title = releaseStore.releaseInfo(version).map(r -> r.title()).orElse("Release " + version);
                    return new VersionedSource(version, title, content.get());
                }
            }
        }
        return new VersionedSource(0, "Built-in Mother Goose curriculum", library);
    }

    private static boolean isSuperAdmin() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static BusinessLogicException headOffice(String what) {
        return new BusinessLogicException(what + " is set by head office and can't be changed at the branch. "
            + "Add your own activity in a free period, or write a teacher note.");
    }

    private void assertClassAccessible(UUID classId) {
        if (accessScope != null) {
            accessScope.assertClassAccessible(classId);
        }
    }

    private boolean canSeeClass(UUID classId) {
        return accessScope == null || accessScope.currentScope().canSeeClass(classId);
    }

    // ------------------------------------------------------------------ library

    @Transactional(readOnly = true)
    public LibrarySummary getLibrary(UUID schoolId) {
        if (schoolId != null) {
            tenantGuard.assertSchoolAccessible(schoolId);
        }
        VersionedSource source = sourceFor(schoolId);
        List<LibraryCalendarWeek> calendar = source.source().calendarWeeks().stream()
            .map(w -> new LibraryCalendarWeek(w.weekNo(), w.month(), w.phase(), w.theme(), w.title(), w.gapWeeksBefore()))
            .toList();
        Map<CurriculumTrack, List<Integer>> contentWeeks = new java.util.EnumMap<>(CurriculumTrack.class);
        for (CurriculumTrack track : CurriculumTrack.values()) {
            contentWeeks.put(track, calendar.stream().map(LibraryCalendarWeek::weekNo)
                .filter(n -> source.source().week(track, n).map(w -> w.days() != null && !w.days().isEmpty()).orElse(false))
                .toList());
        }
        return new LibrarySummary(calendar, contentWeeks, source.version(), source.title());
    }

    /**
     * Copy head office's curriculum (the newest release pushed to this branch, else the built-in one)
     * into a school's academic year. Safe to run again: existing weeks keep their dates, days already
     * marked complete are kept as taught, and periods the school added itself are kept.
     */
    public LoadLibraryResult loadLibrary(LoadLibraryRequest request) {
        if (request.schoolId() == null || request.academicYearId() == null || request.firstMonday() == null) {
            throw new BusinessLogicException("schoolId, academicYearId and firstMonday are required");
        }
        if (request.firstMonday().getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new BusinessLogicException("firstMonday must be a Monday");
        }
        if (request.classes() == null || request.classes().isEmpty()) {
            throw new BusinessLogicException("Map at least one class to a curriculum track");
        }
        tenantGuard.assertSchoolAccessible(request.schoolId());

        AcademicYear year = academicYearRepository.findById(request.academicYearId())
            .filter(y -> request.schoolId().equals(y.getSchoolId()))
            .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));
        Set<UUID> schoolClassIds = academicClassRepository.findBySchoolId(request.schoolId()).stream()
            .map(AcademicClass::getId)
            .collect(Collectors.toSet());
        Set<UUID> seen = new HashSet<>();
        for (ClassTrack mapping : request.classes()) {
            if (mapping.classId() == null || mapping.track() == null) {
                throw new BusinessLogicException("Each class mapping needs classId and track");
            }
            if (!schoolClassIds.contains(mapping.classId())) {
                throw new ResourceNotFoundException("Class not found: " + mapping.classId());
            }
            if (!seen.add(mapping.classId())) {
                throw new BusinessLogicException("Class mapped twice: " + mapping.classId());
            }
        }
        return apply(sourceFor(request.schoolId()), request.schoolId(), year, request.firstMonday(),
            request.classes(), currentUserId());
    }

    /**
     * Head office pushing a release to this branch: copy it into the school's active year, keeping
     * the year's existing dates and class tracks. Classes not yet in the curriculum are matched to a
     * track by name (Playgroup/Nursery, LKG, UKG); classes that match none are left out.
     */
    public LoadLibraryResult applyRelease(UUID schoolId, VersionedSource source, UUID actorId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        AcademicYear year = academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)
            .orElseThrow(() -> new BusinessLogicException("This branch has no active academic session"));
        List<CurriculumWeek> existingWeeks = weekRepository.findByAcademicYearIdOrderByWeekNo(year.getId());
        Map<UUID, CurriculumTrack> tracks = new java.util.LinkedHashMap<>();
        if (!existingWeeks.isEmpty()) {
            classWeekRepository.findByWeekIdIn(existingWeeks.stream().map(CurriculumWeek::getId).toList())
                .forEach(cw -> tracks.putIfAbsent(cw.getClassId(), cw.getTrack()));
        }
        for (AcademicClass c : academicClassRepository.findBySchoolIdAndAcademicYearId(schoolId, year.getId())) {
            if (Boolean.FALSE.equals(c.getIsActive()) || tracks.containsKey(c.getId())) {
                continue;
            }
            CurriculumTrack guessed = guessTrack(c.getName(), c.getCode());
            if (guessed != null) {
                tracks.put(c.getId(), guessed);
            }
        }
        if (tracks.isEmpty()) {
            throw new BusinessLogicException("No Playgroup, Nursery, LKG or UKG classes in the active session");
        }
        LocalDate firstMonday = existingWeeks.isEmpty()
            ? firstMondayOnOrAfter(year.getStartDate())
            : existingWeeks.get(0).getStartDate().minusWeeks(existingWeeks.get(0).getWeekNo() - 1L);
        List<ClassTrack> mapping = tracks.entrySet().stream().map(e -> new ClassTrack(e.getKey(), e.getValue())).toList();
        return apply(source, schoolId, year, firstMonday, mapping, actorId);
    }

    private LoadLibraryResult apply(VersionedSource versioned, UUID schoolId, AcademicYear year, LocalDate firstMonday,
                                    List<ClassTrack> classes, UUID actorId) {
        CurriculumSource source = versioned.source();
        int weeksCreated = 0, classWeeksCreated = 0, dayPlansCreated = 0, filled = 0, kept = 0;
        LocalDate monday = firstMonday;
        boolean first = true;
        for (CalendarWeek calendarWeek : source.calendarWeeks()) {
            if (!first) {
                monday = monday.plusWeeks(1L + calendarWeek.gapWeeksBefore());
            }
            first = false;

            Optional<CurriculumWeek> existingWeek =
                weekRepository.findByAcademicYearIdAndWeekNo(year.getId(), calendarWeek.weekNo());
            CurriculumWeek week;
            if (existingWeek.isPresent()) {
                // Dates stay as the school has them (holiday shifts); theme and title follow head office.
                week = existingWeek.get();
                week.setMonthName(calendarWeek.month());
                week.setTheme(calendarWeek.theme());
                week.setTitle(calendarWeek.title());
                week = weekRepository.save(week);
            } else {
                week = new CurriculumWeek();
                week.setId(UUID.randomUUID());
                week.setSchoolId(schoolId);
                week.setAcademicYearId(year.getId());
                week.setWeekNo(calendarWeek.weekNo());
                week.setMonthName(calendarWeek.month());
                week.setStartDate(monday);
                week.setTheme(calendarWeek.theme());
                week.setTitle(calendarWeek.title());
                week = weekRepository.save(week);
                weeksCreated++;
            }

            for (ClassTrack mapping : classes) {
                Optional<TrackWeek> content = source.week(mapping.track(), calendarWeek.weekNo());

                Optional<CurriculumClassWeek> existingClassWeek =
                    classWeekRepository.findByWeekIdAndClassId(week.getId(), mapping.classId());
                CurriculumClassWeek classWeek;
                if (existingClassWeek.isPresent()) {
                    classWeek = existingClassWeek.get();
                } else {
                    classWeek = new CurriculumClassWeek();
                    classWeek.setId(UUID.randomUUID());
                    classWeek.setWeekId(week.getId());
                    classWeek.setClassId(mapping.classId());
                    classWeek.setTrack(mapping.track());
                    classWeeksCreated++;
                }
                if (content.isPresent()) {
                    classWeek.setLearningOutcome(content.get().learningOutcome());
                    classWeek.setAssessmentChecklist(joinLines(content.get().assessmentChecklist()));
                    classWeek.setClassNote(content.get().trackNote());
                }
                classWeek = classWeekRepository.save(classWeek);

                Map<DayOfWeek, LibraryDay> libraryDays = content
                    .map(c -> c.days() == null ? Map.<DayOfWeek, LibraryDay>of()
                        : c.days().stream().collect(Collectors.toMap(LibraryDay::day, Function.identity(), (a, b) -> a)))
                    .orElse(Map.of());

                for (DayOfWeek dayOfWeek : SCHOOL_DAYS) {
                    Optional<CurriculumDayPlan> existingDay =
                        dayPlanRepository.findByClassWeekIdAndDayOfWeek(classWeek.getId(), dayOfWeek);
                    CurriculumDayPlan day;
                    if (existingDay.isPresent()) {
                        day = existingDay.get();
                    } else {
                        day = new CurriculumDayPlan();
                        day.setId(UUID.randomUUID());
                        day.setClassWeekId(classWeek.getId());
                        day.setClassId(mapping.classId());
                        day.setDayOfWeek(dayOfWeek);
                        day.setPlanDate(week.getStartDate().plusDays(dayOfWeek.getValue() - 1L));
                        dayPlansCreated++;
                    }

                    LibraryDay libraryDay = libraryDays.get(dayOfWeek);
                    if (libraryDay != null && day.getStatus() == DayPlanStatus.COMPLETED) {
                        // Already taught: keep the record of what was actually done.
                        kept++;
                    } else if (libraryDay != null) {
                        day.setTitle(libraryDay.title());
                        day.setHomeConnection(libraryDay.homeConnection());
                        day = dayPlanRepository.save(day);
                        replaceMandatedPeriods(day.getId(), libraryDay.periods());
                        filled++;
                        continue;
                    }
                    dayPlanRepository.save(day);
                }
            }
        }
        if (appliedRepository != null) {
            CurriculumReleaseApplied applied = new CurriculumReleaseApplied();
            applied.setId(UUID.randomUUID());
            applied.setVersion(versioned.version());
            applied.setAcademicYearId(year.getId());
            applied.setAppliedAt(LocalDateTime.now());
            applied.setAppliedBy(actorId);
            applied.setDaysUpdated(filled);
            applied.setDaysKept(kept);
            appliedRepository.save(applied);
        }
        return new LoadLibraryResult(weeksCreated, classWeeksCreated, dayPlansCreated, filled, kept,
            versioned.version(), versioned.title());
    }

    private static final Pattern UKG = Pattern.compile("\\bukg\\b|upper\\s*k|senior\\s*k|kg\\s*2|kg-?ii");
    private static final Pattern LKG_PATTERN = Pattern.compile("\\blkg\\b|lower\\s*k|junior\\s*k|kg\\s*1|kg-?i\\b");
    private static final Pattern PLAY = Pattern.compile("play|nursery|pre-?nursery|toddler");

    /** Track for a class name or code (same rules as the Load curriculum screen); null when none fits. */
    static CurriculumTrack guessTrack(String name, String code) {
        String text = ((name == null ? "" : name) + " " + (code == null ? "" : code)).toLowerCase();
        if (UKG.matcher(text).find()) return CurriculumTrack.UKG;
        if (LKG_PATTERN.matcher(text).find()) return CurriculumTrack.LKG;
        if (PLAY.matcher(text).find()) return CurriculumTrack.PLAY_NURSERY;
        return null;
    }

    static LocalDate firstMondayOnOrAfter(LocalDate date) {
        LocalDate d = date;
        while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    private static UUID currentUserId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser principal) {
            return principal.getUserId();
        }
        return null;
    }

    /**
     * Replace a day's head-office periods with {@code periods}, keeping the school's own periods.
     * A school period sitting in a slot head office now uses moves to the next free slot.
     */
    private void replaceMandatedPeriods(UUID dayPlanId, List<LibraryPeriod> periods) {
        List<CurriculumPeriod> existing = periodRepository.findByDayPlanIdOrderByPeriodNo(dayPlanId);
        existing.stream().filter(CurriculumPeriod::isMandated).forEach(periodRepository::delete);
        periodRepository.flush();
        List<LibraryPeriod> incoming = periods == null ? List.of() : periods;
        Set<Integer> taken = incoming.stream().map(LibraryPeriod::periodNo).collect(Collectors.toCollection(HashSet::new));
        List<CurriculumPeriod> local = existing.stream().filter(p -> !p.isMandated()).toList();
        local.forEach(p -> taken.add(p.getPeriodNo()));
        Set<Integer> headOfficeSlots = incoming.stream().map(LibraryPeriod::periodNo).collect(Collectors.toSet());
        for (CurriculumPeriod own : local) {
            if (headOfficeSlots.contains(own.getPeriodNo())) {
                int free = 1;
                while (taken.contains(free)) {
                    free++;
                }
                taken.add(free);
                own.setPeriodNo(free);
                periodRepository.save(own);
            }
        }
        periodRepository.flush();
        insertPeriods(dayPlanId, incoming);
    }

    private void insertPeriods(UUID dayPlanId, List<LibraryPeriod> periods) {
        for (LibraryPeriod source : periods) {
            CurriculumPeriod period = new CurriculumPeriod();
            period.setId(UUID.randomUUID());
            period.setDayPlanId(dayPlanId);
            period.setPeriodNo(source.periodNo());
            period.setSubject(source.subject());
            period.setLearningDomain(source.learningDomain());
            period.setTopic(source.topic());
            period.setObjective(source.objective());
            period.setMaterials(source.materials());
            period.setActivitySteps(joinLines(source.steps()));
            period.setAssessment(source.assessment());
            period.setDurationMinutes(source.durationMinutes());
            period.setSource(CurriculumPeriod.SOURCE_HO);
            periodRepository.save(period);
        }
    }

    // ------------------------------------------------------------------ reads

    @Transactional(readOnly = true)
    public List<WeekSummary> getWeeks(UUID schoolId, UUID academicYearId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        List<CurriculumWeek> weeks = weekRepository.findByAcademicYearIdOrderByWeekNo(academicYearId).stream()
            .filter(w -> w.getSchoolId().equals(schoolId))
            .toList();
        if (weeks.isEmpty()) {
            return List.of();
        }
        List<CurriculumClassWeek> classWeeks =
            classWeekRepository.findByWeekIdIn(weeks.stream().map(CurriculumWeek::getId).toList());
        Map<UUID, UUID> weekByClassWeek = classWeeks.stream()
            .collect(Collectors.toMap(CurriculumClassWeek::getId, CurriculumClassWeek::getWeekId));
        List<CurriculumDayPlan> days = classWeeks.isEmpty() ? List.of()
            : dayPlanRepository.findByClassWeekIdInOrderByPlanDate(new ArrayList<>(weekByClassWeek.keySet()));
        Map<UUID, List<CurriculumDayPlan>> daysByWeek = days.stream()
            .collect(Collectors.groupingBy(d -> weekByClassWeek.get(d.getClassWeekId())));
        boolean family = familyOnly();
        return weeks.stream()
            .filter(w -> !(family && w.isHiddenFromParents()))
            .map(w -> summary(w, daysByWeek.getOrDefault(w.getId(), List.of())))
            .toList();
    }

    /** A parent or student with no staff role: they don't see weeks the school keeps from parents. */
    private static boolean familyOnly() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return false;
        java.util.Set<String> roles = auth.getAuthorities().stream().map(a -> a.getAuthority()).collect(Collectors.toSet());
        boolean family = roles.contains("ROLE_PARENT") || roles.contains("ROLE_STUDENT");
        boolean staff = roles.stream().anyMatch(r -> r.equals("ROLE_SCHOOL_ADMIN") || r.equals("ROLE_PRINCIPAL") || r.equals("ROLE_TEACHER")
            || r.equals("ROLE_SUPER_ADMIN") || r.equals("ROLE_ACCOUNTANT") || r.equals("ROLE_STAFF"));
        return family && !staff;
    }

    /** Admins keep a week's plan from parents, or share it again. */
    public WeekSummary setParentVisibility(UUID weekId, boolean hidden) {
        CurriculumWeek week = accessibleWeek(weekId);
        week.setHiddenFromParents(hidden);
        week = weekRepository.save(week);
        return summary(week, daysOfWeek(week));
    }

    /** The release this session was loaded from and the newest one head office pushed to the branch. */
    @Transactional(readOnly = true)
    public CurriculumVersion version(UUID schoolId, UUID academicYearId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        boolean loaded = weekRepository.findByAcademicYearIdOrderByWeekNo(academicYearId).stream().anyMatch(w -> w.getSchoolId().equals(schoolId));
        Optional<CurriculumReleaseApplied> applied = appliedRepository == null ? Optional.empty()
            : appliedRepository.findFirstByAcademicYearIdOrderByAppliedAtDesc(academicYearId);
        Integer appliedVersion = applied.map(CurriculumReleaseApplied::getVersion).orElse(loaded ? 0 : null);
        VersionedSource source = sourceFor(schoolId);
        return new CurriculumVersion(appliedVersion, applied.map(CurriculumReleaseApplied::getAppliedAt).orElse(null),
            source.version(), source.title(), appliedVersion != null && source.version() > appliedVersion);
    }

    /** Weeks of the school's active session (what parents and teachers browse). */
    @Transactional(readOnly = true)
    public List<WeekSummary> getCurrentYearWeeks(UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId)
            .map(y -> getWeeks(schoolId, y.getId()))
            .orElse(List.of());
    }

    @Transactional(readOnly = true)
    public WeekDetail getWeek(UUID weekId, UUID classId) {
        CurriculumWeek week = accessibleWeek(weekId);
        if (classId != null) {
            assertClassAccessible(classId);
        }
        List<CurriculumClassWeek> classWeeks = classWeekRepository.findByWeekId(weekId).stream()
            .filter(cw -> classId == null || cw.getClassId().equals(classId))
            .filter(cw -> canSeeClass(cw.getClassId()))
            .toList();
        List<CurriculumDayPlan> days = classWeeks.isEmpty() ? List.of()
            : dayPlanRepository.findByClassWeekIdInOrderByPlanDate(classWeeks.stream().map(CurriculumClassWeek::getId).toList());
        Map<UUID, List<PeriodView>> periods = periodsByDay(days);
        Map<LocalDate, String> closed = closedReasons(week.getSchoolId(), days);
        Map<UUID, List<CurriculumDayPlan>> daysByClassWeek = days.stream()
            .collect(Collectors.groupingBy(CurriculumDayPlan::getClassWeekId));
        List<ClassWeekView> classViews = classWeeks.stream()
            .sorted(Comparator.comparing(CurriculumClassWeek::getTrack).thenComparing(cw -> cw.getClassId().toString()))
            .map(cw -> new ClassWeekView(cw.getId(), cw.getClassId(), cw.getTrack(), cw.getLearningOutcome(),
                splitLines(cw.getAssessmentChecklist()), cw.getClassNote(),
                daysByClassWeek.getOrDefault(cw.getId(), List.of()).stream()
                    .map(d -> dayView(d, periods.getOrDefault(d.getId(), List.of()), closed.get(d.getPlanDate())))
                    .toList()))
            .toList();
        return new WeekDetail(summary(week, days), classViews);
    }

    /** The plan for one class on one date (a teacher's "Today" view). */
    @Transactional(readOnly = true)
    public DayDetail getDay(UUID schoolId, UUID classId, LocalDate date) {
        tenantGuard.assertSchoolAccessible(schoolId);
        assertClassAccessible(classId);
        CurriculumDayPlan day = dayPlanRepository.findByClassIdAndPlanDate(classId, date)
            .orElseThrow(() -> new ResourceNotFoundException("No curriculum plan for this class on " + date));
        CurriculumClassWeek classWeek = classWeekRepository.findById(day.getClassWeekId())
            .orElseThrow(() -> new ResourceNotFoundException("Curriculum week not found"));
        CurriculumWeek week = weekRepository.findById(classWeek.getWeekId())
            .filter(w -> w.getSchoolId().equals(schoolId))
            .orElseThrow(() -> new ResourceNotFoundException("No curriculum plan for this class on " + date));
        List<CurriculumDayPlan> weekDays =
            dayPlanRepository.findByClassWeekIdInOrderByPlanDate(List.of(classWeek.getId()));
        return new DayDetail(summary(week, weekDays), classWeek.getLearningOutcome(),
            splitLines(classWeek.getAssessmentChecklist()), classWeek.getClassNote(),
            dayView(day, periodViews(periodRepository.findByDayPlanIdOrderByPeriodNo(day.getId())),
                closedReasons(schoolId, List.of(day)).get(day.getPlanDate())));
    }

    /** What parents see for their child's class in a week. */
    @Transactional(readOnly = true)
    public ParentWeekSummary getParentWeek(UUID weekId, UUID classId) {
        if (classId == null) {
            throw new BusinessLogicException("classId is required");
        }
        CurriculumWeek week = accessibleWeek(weekId);
        assertClassAccessible(classId);
        if (week.isHiddenFromParents() && familyOnly()) {
            throw new ResourceNotFoundException("The school hasn't shared this week's plan yet");
        }
        CurriculumClassWeek classWeek = classWeekRepository.findByWeekIdAndClassId(weekId, classId)
            .orElseThrow(() -> new ResourceNotFoundException("This class has no plan for the week"));
        List<CurriculumDayPlan> days = dayPlanRepository.findByClassWeekIdInOrderByPlanDate(List.of(classWeek.getId()));
        Map<UUID, List<PeriodView>> periods = periodsByDay(days);
        Map<LocalDate, String> closed = closedReasons(week.getSchoolId(), days);
        List<ParentDay> parentDays = days.stream()
            .map(d -> new ParentDay(d.getDayOfWeek(), d.getPlanDate(), d.getTitle(),
                periods.getOrDefault(d.getId(), List.of()).stream()
                    .map(p -> p.subject() + ": " + p.topic())
                    .toList(),
                d.getHomeConnection(), d.getStatus(), closed.get(d.getPlanDate())))
            .toList();
        return new ParentWeekSummary(week.getWeekNo(), week.getMonthName(), week.getStartDate(), week.getTheme(),
            week.getTitle(), classWeek.getLearningOutcome(), parentDays);
    }

    /** Curriculum health of this branch's active session, for head office (runs in the branch database). */
    @Transactional(readOnly = true)
    public BranchCurriculumStats branchStats(UUID schoolId, LocalDate today) {
        Optional<AcademicYear> active = academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId);
        if (active.isEmpty()) {
            return new BranchCurriculumStats(null, null, null, 0, 0, 0, 0, 0, null);
        }
        AcademicYear year = active.get();
        int classesTotal = (int) academicClassRepository.findBySchoolIdAndAcademicYearId(schoolId, year.getId()).stream()
            .filter(c -> !Boolean.FALSE.equals(c.getIsActive())).count();
        List<CurriculumWeek> weeks = weekRepository.findByAcademicYearIdOrderByWeekNo(year.getId());
        List<CurriculumClassWeek> classWeeks = weeks.isEmpty() ? List.of()
            : classWeekRepository.findByWeekIdIn(weeks.stream().map(CurriculumWeek::getId).toList());
        int classesWithPlan = (int) classWeeks.stream().map(CurriculumClassWeek::getClassId).distinct().count();
        List<CurriculumDayPlan> days = classWeeks.isEmpty() ? List.of()
            : dayPlanRepository.findByClassWeekIdInOrderByPlanDate(classWeeks.stream().map(CurriculumClassWeek::getId).toList());
        // Days the school calendar marks closed (holidays, breaks, weekly off) are not lesson days that were due.
        Set<LocalDate> closed = calendar == null || days.isEmpty() ? Set.of()
            : calendar.closedDays(schoolId, days.get(0).getPlanDate(), today).keySet();
        List<CurriculumDayPlan> due = days.stream()
            .filter(d -> !d.getPlanDate().isAfter(today) && !closed.contains(d.getPlanDate())).toList();
        int completed = (int) due.stream().filter(d -> d.getStatus() == DayPlanStatus.COMPLETED).count();
        LocalDateTime lastCompleted = days.stream().map(CurriculumDayPlan::getCompletedAt).filter(Objects::nonNull)
            .max(Comparator.naturalOrder()).orElse(null);
        int localPeriods = days.isEmpty() ? 0 : (int) periodRepository
            .findByDayPlanIdInOrderByPeriodNo(days.stream().map(CurriculumDayPlan::getId).toList()).stream()
            .filter(p -> !p.isMandated()).count();
        Optional<CurriculumReleaseApplied> applied = appliedRepository == null ? Optional.empty()
            : appliedRepository.findFirstByAcademicYearIdOrderByAppliedAtDesc(year.getId());
        return new BranchCurriculumStats(year.getName(),
            applied.map(CurriculumReleaseApplied::getVersion).orElse(weeks.isEmpty() ? null : 0),
            applied.map(CurriculumReleaseApplied::getAppliedAt).orElse(null),
            classesTotal, classesWithPlan, due.size(), completed, localPeriods, lastCompleted);
    }

    // ------------------------------------------------------------------ edits

    public WeekSummary updateWeek(UUID weekId, UpdateWeekRequest request) {
        if (!isSuperAdmin()) {
            throw headOffice("The week's theme");
        }
        CurriculumWeek week = accessibleWeek(weekId);
        if (request.theme() != null) {
            if (request.theme().isBlank()) {
                throw new BusinessLogicException("theme cannot be blank");
            }
            week.setTheme(request.theme().trim());
        }
        if (request.title() != null) {
            week.setTitle(request.title().trim());
        }
        week = weekRepository.save(week);
        return summary(week, daysOfWeek(week));
    }

    /**
     * Move this week and every later week by {@code weeks} (positive for a holiday break,
     * negative to pull back), keeping each day plan on the same weekday.
     */
    public List<WeekSummary> shiftWeeks(UUID weekId, ShiftWeeksRequest request) {
        if (request.weeks() == 0) {
            throw new BusinessLogicException("weeks must not be 0");
        }
        CurriculumWeek from = accessibleWeek(weekId);
        if (request.weeks() < 0) {
            Optional<CurriculumWeek> previous = weekRepository
                .findByAcademicYearIdAndWeekNo(from.getAcademicYearId(), from.getWeekNo() - 1);
            LocalDate newStart = from.getStartDate().plusWeeks(request.weeks());
            if (previous.isPresent() && !newStart.isAfter(previous.get().getStartDate())) {
                throw new BusinessLogicException("Week would overlap week " + previous.get().getWeekNo());
            }
        }
        List<CurriculumWeek> weeks = weekRepository
            .findByAcademicYearIdAndWeekNoGreaterThanEqualOrderByWeekNo(from.getAcademicYearId(), from.getWeekNo());
        for (CurriculumWeek week : weeks) {
            week.setStartDate(week.getStartDate().plusWeeks(request.weeks()));
            weekRepository.save(week);
            for (CurriculumDayPlan day : daysOfWeek(week)) {
                day.setPlanDate(day.getPlanDate().plusWeeks(request.weeks()));
                dayPlanRepository.save(day);
            }
        }
        return getWeeks(from.getSchoolId(), from.getAcademicYearId());
    }

    public ClassWeekView updateClassWeek(UUID classWeekId, UpdateClassWeekRequest request) {
        CurriculumClassWeek classWeek = classWeekRepository.findById(classWeekId)
            .orElseThrow(() -> new ResourceNotFoundException("Curriculum class week not found"));
        accessibleWeek(classWeek.getWeekId());
        assertClassAccessible(classWeek.getClassId());
        if (!isSuperAdmin() && (request.learningOutcome() != null || request.assessmentChecklist() != null)) {
            throw headOffice("The week's learning outcome and checklist");
        }
        if (request.learningOutcome() != null) {
            classWeek.setLearningOutcome(request.learningOutcome());
        }
        if (request.assessmentChecklist() != null) {
            classWeek.setAssessmentChecklist(joinLines(request.assessmentChecklist()));
        }
        if (request.classNote() != null) {
            classWeek.setClassNote(request.classNote());
        }
        classWeek = classWeekRepository.save(classWeek);
        List<CurriculumDayPlan> days = dayPlanRepository.findByClassWeekIdInOrderByPlanDate(List.of(classWeek.getId()));
        Map<UUID, List<PeriodView>> periods = periodsByDay(days);
        return new ClassWeekView(classWeek.getId(), classWeek.getClassId(), classWeek.getTrack(),
            classWeek.getLearningOutcome(), splitLines(classWeek.getAssessmentChecklist()), classWeek.getClassNote(),
            days.stream().map(d -> dayView(d, periods.getOrDefault(d.getId(), List.of()))).toList());
    }

    public DayPlanView updateDayPlan(UUID dayPlanId, UpdateDayPlanRequest request) {
        CurriculumDayPlan day = accessibleDay(dayPlanId);
        // Head office sets the day's title and home connection; a branch may fill them in only where head office left them empty.
        if (request.title() != null && !Objects.equals(blankToNull(request.title()), blankToNull(day.getTitle()))) {
            if (!isBlank(day.getTitle()) && !isSuperAdmin()) {
                throw headOffice("The day's title");
            }
            day.setTitle(blankToNull(request.title()));
            day.setCustomized(true);
        }
        if (request.homeConnection() != null
            && !Objects.equals(blankToNull(request.homeConnection()), blankToNull(day.getHomeConnection()))) {
            if (!isBlank(day.getHomeConnection()) && !isSuperAdmin()) {
                throw headOffice("The home connection");
            }
            day.setHomeConnection(blankToNull(request.homeConnection()));
            day.setCustomized(true);
        }
        if (request.teacherNote() != null) {
            day.setTeacherNote(request.teacherNote());
        }
        day = dayPlanRepository.save(day);
        return dayView(day, periodViews(periodRepository.findByDayPlanIdOrderByPeriodNo(day.getId())));
    }

    /** Create or replace period {@code periodNo} of a day plan. */
    public PeriodView savePeriod(UUID dayPlanId, int periodNo, PeriodRequest request) {
        if (periodNo < 1 || periodNo > 12) {
            throw new BusinessLogicException("periodNo must be between 1 and 12");
        }
        if (isBlank(request.subject()) || isBlank(request.topic())) {
            throw new BusinessLogicException("subject and topic are required");
        }
        CurriculumDayPlan day = accessibleDay(dayPlanId);
        CurriculumPeriod period = periodRepository.findByDayPlanIdAndPeriodNo(dayPlanId, periodNo)
            .orElseGet(() -> {
                CurriculumPeriod created = new CurriculumPeriod();
                created.setId(UUID.randomUUID());
                created.setDayPlanId(dayPlanId);
                created.setPeriodNo(periodNo);
                created.setSource(CurriculumPeriod.SOURCE_LOCAL);
                return created;
            });
        if (period.isMandated() && !isSuperAdmin()) {
            throw headOffice("P" + periodNo);
        }
        period.setSubject(request.subject().trim());
        period.setLearningDomain(request.learningDomain());
        period.setTopic(request.topic().trim());
        period.setObjective(request.objective());
        period.setMaterials(request.materials());
        period.setActivitySteps(joinLines(request.activitySteps()));
        period.setAssessment(request.assessment());
        period.setVideoUrl(request.videoUrl());
        period.setDurationMinutes(request.durationMinutes());
        period = periodRepository.save(period);
        markCustomized(day);
        return periodView(period);
    }

    public void deletePeriod(UUID dayPlanId, int periodNo) {
        CurriculumDayPlan day = accessibleDay(dayPlanId);
        CurriculumPeriod period = periodRepository.findByDayPlanIdAndPeriodNo(dayPlanId, periodNo)
            .orElseThrow(() -> new ResourceNotFoundException("Period not found"));
        if (period.isMandated() && !isSuperAdmin()) {
            throw headOffice("P" + periodNo);
        }
        periodRepository.delete(period);
        markCustomized(day);
        auditDelete(null, "LESSON_PERIOD_DELETED", "CURRICULUM_PERIOD", period.getId(),
            java.util.Map.of("dayPlanId", dayPlanId.toString(), "periodNo", periodNo));
    }

    public PeriodView setPeriodDone(UUID periodId, boolean done) {
        CurriculumPeriod period = periodRepository.findById(periodId)
            .orElseThrow(() -> new ResourceNotFoundException("Period not found"));
        accessibleDay(period.getDayPlanId());
        period.setDone(done);
        return periodView(periodRepository.save(period));
    }

    public DayPlanView completeDay(UUID dayPlanId, CompleteDayRequest request, UUID userId) {
        CurriculumDayPlan day = accessibleDay(dayPlanId);
        if (request.completed() && calendar != null) {
            UUID schoolId = classWeekRepository.findById(day.getClassWeekId())
                .flatMap(cw -> weekRepository.findById(cw.getWeekId())).map(CurriculumWeek::getSchoolId).orElse(null);
            calendar.assertOpen(schoolId, day.getPlanDate(), "Lessons can't be marked done on a closed day.");
        }
        if (request.completed()) {
            day.setStatus(DayPlanStatus.COMPLETED);
            day.setCompletedBy(userId);
            day.setCompletedAt(LocalDateTime.now());
        } else {
            day.setStatus(DayPlanStatus.PLANNED);
            day.setCompletedBy(null);
            day.setCompletedAt(null);
        }
        if (request.teacherNote() != null) {
            day.setTeacherNote(request.teacherNote());
        }
        day = dayPlanRepository.save(day);
        return dayView(day, periodViews(periodRepository.findByDayPlanIdOrderByPeriodNo(day.getId())));
    }

    // ------------------------------------------------------------------ helpers

    private void markCustomized(CurriculumDayPlan day) {
        if (!day.isCustomized()) {
            day.setCustomized(true);
            dayPlanRepository.save(day);
        }
    }

    private CurriculumWeek accessibleWeek(UUID weekId) {
        CurriculumWeek week = weekRepository.findById(weekId)
            .orElseThrow(() -> new ResourceNotFoundException("Curriculum week not found"));
        tenantGuard.assertSchoolAccessible(week.getSchoolId());
        return week;
    }

    private CurriculumDayPlan accessibleDay(UUID dayPlanId) {
        CurriculumDayPlan day = dayPlanRepository.findById(dayPlanId)
            .orElseThrow(() -> new ResourceNotFoundException("Day plan not found"));
        CurriculumClassWeek classWeek = classWeekRepository.findById(day.getClassWeekId())
            .orElseThrow(() -> new ResourceNotFoundException("Curriculum week not found"));
        accessibleWeek(classWeek.getWeekId());
        assertClassAccessible(day.getClassId());
        return day;
    }

    private List<CurriculumDayPlan> daysOfWeek(CurriculumWeek week) {
        List<UUID> classWeekIds = classWeekRepository.findByWeekId(week.getId()).stream()
            .map(CurriculumClassWeek::getId).toList();
        return classWeekIds.isEmpty() ? List.of() : dayPlanRepository.findByClassWeekIdInOrderByPlanDate(classWeekIds);
    }

    private Map<UUID, List<PeriodView>> periodsByDay(List<CurriculumDayPlan> days) {
        if (days.isEmpty()) {
            return Map.of();
        }
        return periodRepository.findByDayPlanIdInOrderByPeriodNo(days.stream().map(CurriculumDayPlan::getId).toList())
            .stream()
            .collect(Collectors.groupingBy(CurriculumPeriod::getDayPlanId,
                Collectors.mapping(CurriculumService::periodView, Collectors.toList())));
    }

    private static WeekSummary summary(CurriculumWeek week, List<CurriculumDayPlan> days) {
        int completed = (int) days.stream().filter(d -> d.getStatus() == DayPlanStatus.COMPLETED).count();
        return new WeekSummary(week.getId(), week.getWeekNo(), week.getMonthName(), week.getStartDate(),
            week.getStartDate().plusDays(4), week.getTheme(), week.getTitle(), days.size(), completed, week.isHiddenFromParents());
    }

    private static DayPlanView dayView(CurriculumDayPlan day, List<PeriodView> periods) {
        return dayView(day, periods, null);
    }

    private static DayPlanView dayView(CurriculumDayPlan day, List<PeriodView> periods, String closedReason) {
        return new DayPlanView(day.getId(), day.getClassId(), day.getDayOfWeek(), day.getPlanDate(), day.getTitle(),
            day.getHomeConnection(), day.getTeacherNote(), day.getStatus(), day.isCustomized(),
            day.getCompletedBy(), day.getCompletedAt(), periods, closedReason);
    }

    private static List<PeriodView> periodViews(List<CurriculumPeriod> periods) {
        return periods.stream().map(CurriculumService::periodView).toList();
    }

    private static PeriodView periodView(CurriculumPeriod p) {
        return new PeriodView(p.getId(), p.getPeriodNo(), p.getSubject(), p.getLearningDomain(), p.getTopic(),
            p.getObjective(), p.getMaterials(), splitLines(p.getActivitySteps()), p.getAssessment(),
            p.getVideoUrl(), p.getDurationMinutes(), p.isDone(), p.isMandated());
    }

    static String joinLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        return lines.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty())
            .collect(Collectors.joining("\n"));
    }

    static List<String> splitLines(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(text.split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
