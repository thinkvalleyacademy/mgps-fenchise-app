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
import com.mgps.curriculum.entity.CurriculumWeek;
import com.mgps.curriculum.entity.DayPlanStatus;
import com.mgps.curriculum.library.CurriculumLibrary;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.LibraryDay;
import com.mgps.curriculum.library.LibraryModels.LibraryPeriod;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;
import com.mgps.curriculum.repository.CurriculumClassWeekRepository;
import com.mgps.curriculum.repository.CurriculumDayPlanRepository;
import com.mgps.curriculum.repository.CurriculumPeriodRepository;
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
import java.util.stream.Collectors;

/**
 * Daily class-wise curriculum: loading the built-in library into a school's year,
 * reading weeks and days, editing plans and marking them done.
 */
@Service
@Transactional
public class CurriculumService {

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
    public LibrarySummary getLibrary() {
        List<LibraryCalendarWeek> calendar = library.calendarWeeks().stream()
            .map(w -> new LibraryCalendarWeek(w.weekNo(), w.month(), w.phase(), w.theme(), w.title(), w.gapWeeksBefore()))
            .toList();
        return new LibrarySummary(calendar, library.availableWeeks());
    }

    /**
     * Copy the built-in curriculum into a school's academic year. Safe to run again: existing weeks
     * keep their dates and themes, and day plans anyone has edited are left untouched. Run it again
     * after an app update to pick up newly written library weeks.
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

        int weeksCreated = 0, classWeeksCreated = 0, dayPlansCreated = 0, filled = 0, skipped = 0;
        LocalDate monday = request.firstMonday();
        boolean first = true;
        for (CalendarWeek calendarWeek : library.calendarWeeks()) {
            if (!first) {
                monday = monday.plusWeeks(1L + calendarWeek.gapWeeksBefore());
            }
            first = false;

            Optional<CurriculumWeek> existingWeek =
                weekRepository.findByAcademicYearIdAndWeekNo(year.getId(), calendarWeek.weekNo());
            CurriculumWeek week;
            if (existingWeek.isPresent()) {
                week = existingWeek.get();
            } else {
                week = new CurriculumWeek();
                week.setId(UUID.randomUUID());
                week.setSchoolId(request.schoolId());
                week.setAcademicYearId(year.getId());
                week.setWeekNo(calendarWeek.weekNo());
                week.setMonthName(calendarWeek.month());
                week.setStartDate(monday);
                week.setTheme(calendarWeek.theme());
                week.setTitle(calendarWeek.title());
                week = weekRepository.save(week);
                weeksCreated++;
            }

            for (ClassTrack mapping : request.classes()) {
                Optional<TrackWeek> content = library.week(mapping.track(), calendarWeek.weekNo());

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
                    if (isBlank(classWeek.getLearningOutcome())) {
                        classWeek.setLearningOutcome(content.get().learningOutcome());
                    }
                    if (isBlank(classWeek.getAssessmentChecklist())) {
                        classWeek.setAssessmentChecklist(joinLines(content.get().assessmentChecklist()));
                    }
                    if (isBlank(classWeek.getClassNote())) {
                        classWeek.setClassNote(content.get().trackNote());
                    }
                }
                classWeek = classWeekRepository.save(classWeek);

                Map<DayOfWeek, LibraryDay> libraryDays = content
                    .map(c -> c.days() == null ? Map.<DayOfWeek, LibraryDay>of()
                        : c.days().stream().collect(Collectors.toMap(LibraryDay::day, Function.identity())))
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
                    if (libraryDay != null) {
                        if (day.isCustomized() || day.getStatus() == DayPlanStatus.COMPLETED) {
                            skipped++;
                        } else {
                            day.setTitle(libraryDay.title());
                            day.setHomeConnection(libraryDay.homeConnection());
                            day = dayPlanRepository.save(day);
                            replacePeriods(day.getId(), libraryDay.periods());
                            filled++;
                            continue;
                        }
                    }
                    dayPlanRepository.save(day);
                }
            }
        }
        return new LoadLibraryResult(weeksCreated, classWeeksCreated, dayPlansCreated, filled, skipped);
    }

    private void replacePeriods(UUID dayPlanId, List<LibraryPeriod> periods) {
        periodRepository.deleteByDayPlanId(dayPlanId);
        periodRepository.flush();
        if (periods == null) {
            return;
        }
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
        return weeks.stream()
            .map(w -> summary(w, daysByWeek.getOrDefault(w.getId(), List.of())))
            .toList();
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
        Map<UUID, List<CurriculumDayPlan>> daysByClassWeek = days.stream()
            .collect(Collectors.groupingBy(CurriculumDayPlan::getClassWeekId));
        List<ClassWeekView> classViews = classWeeks.stream()
            .sorted(Comparator.comparing(CurriculumClassWeek::getTrack).thenComparing(cw -> cw.getClassId().toString()))
            .map(cw -> new ClassWeekView(cw.getId(), cw.getClassId(), cw.getTrack(), cw.getLearningOutcome(),
                splitLines(cw.getAssessmentChecklist()), cw.getClassNote(),
                daysByClassWeek.getOrDefault(cw.getId(), List.of()).stream()
                    .map(d -> dayView(d, periods.getOrDefault(d.getId(), List.of())))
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
            dayView(day, periodViews(periodRepository.findByDayPlanIdOrderByPeriodNo(day.getId()))));
    }

    /** What parents see for their child's class in a week. */
    @Transactional(readOnly = true)
    public ParentWeekSummary getParentWeek(UUID weekId, UUID classId) {
        if (classId == null) {
            throw new BusinessLogicException("classId is required");
        }
        CurriculumWeek week = accessibleWeek(weekId);
        assertClassAccessible(classId);
        CurriculumClassWeek classWeek = classWeekRepository.findByWeekIdAndClassId(weekId, classId)
            .orElseThrow(() -> new ResourceNotFoundException("This class has no plan for the week"));
        List<CurriculumDayPlan> days = dayPlanRepository.findByClassWeekIdInOrderByPlanDate(List.of(classWeek.getId()));
        Map<UUID, List<PeriodView>> periods = periodsByDay(days);
        List<ParentDay> parentDays = days.stream()
            .map(d -> new ParentDay(d.getDayOfWeek(), d.getPlanDate(), d.getTitle(),
                periods.getOrDefault(d.getId(), List.of()).stream()
                    .map(p -> p.subject() + ": " + p.topic())
                    .toList(),
                d.getHomeConnection(), d.getStatus()))
            .toList();
        return new ParentWeekSummary(week.getWeekNo(), week.getMonthName(), week.getStartDate(), week.getTheme(),
            week.getTitle(), classWeek.getLearningOutcome(), parentDays);
    }

    // ------------------------------------------------------------------ edits

    public WeekSummary updateWeek(UUID weekId, UpdateWeekRequest request) {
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
        if (request.title() != null && !Objects.equals(request.title(), day.getTitle())) {
            day.setTitle(request.title());
            day.setCustomized(true);
        }
        if (request.homeConnection() != null && !Objects.equals(request.homeConnection(), day.getHomeConnection())) {
            day.setHomeConnection(request.homeConnection());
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
                return created;
            });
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
        periodRepository.delete(period);
        markCustomized(day);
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
            week.getStartDate().plusDays(4), week.getTheme(), week.getTitle(), days.size(), completed);
    }

    private static DayPlanView dayView(CurriculumDayPlan day, List<PeriodView> periods) {
        return new DayPlanView(day.getId(), day.getClassId(), day.getDayOfWeek(), day.getPlanDate(), day.getTitle(),
            day.getHomeConnection(), day.getTeacherNote(), day.getStatus(), day.isCustomized(),
            day.getCompletedBy(), day.getCompletedAt(), periods);
    }

    private static List<PeriodView> periodViews(List<CurriculumPeriod> periods) {
        return periods.stream().map(CurriculumService::periodView).toList();
    }

    private static PeriodView periodView(CurriculumPeriod p) {
        return new PeriodView(p.getId(), p.getPeriodNo(), p.getSubject(), p.getLearningDomain(), p.getTopic(),
            p.getObjective(), p.getMaterials(), splitLines(p.getActivitySteps()), p.getAssessment(),
            p.getVideoUrl(), p.getDurationMinutes(), p.isDone());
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
}
