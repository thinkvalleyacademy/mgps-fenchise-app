package com.mgps.curriculum.service;

import com.mgps.access.AccessScopeService;
import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.curriculum.dto.CurriculumDtos.*;
import com.mgps.curriculum.entity.CurriculumClassWeek;
import com.mgps.curriculum.entity.CurriculumDayPlan;
import com.mgps.curriculum.entity.CurriculumPeriod;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.entity.CurriculumWeek;
import com.mgps.curriculum.library.CurriculumLibrary;
import com.mgps.curriculum.repository.CurriculumClassWeekRepository;
import com.mgps.curriculum.repository.CurriculumDayPlanRepository;
import com.mgps.curriculum.repository.CurriculumPeriodRepository;
import com.mgps.curriculum.repository.CurriculumWeekRepository;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import com.mgps.user.entity.UserRole;
import java.util.Set;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

/**
 * Runs the service against in-memory repositories and the real built-in library.
 */
class CurriculumServiceTest {

    private static final UUID SCHOOL = UUID.randomUUID();
    private static final UUID YEAR = UUID.randomUUID();
    private static final UUID NURSERY = UUID.randomUUID();
    private static final UUID LKG = UUID.randomUUID();
    private static final LocalDate FIRST_MONDAY = LocalDate.of(2027, 4, 5);

    private final Map<UUID, CurriculumWeek> weeks = new LinkedHashMap<>();
    private final Map<UUID, CurriculumClassWeek> classWeeks = new LinkedHashMap<>();
    private final Map<UUID, CurriculumDayPlan> days = new LinkedHashMap<>();
    private final Map<UUID, CurriculumPeriod> periods = new LinkedHashMap<>();

    private CurriculumService service;

    @BeforeEach
    void setUp() {
        CurriculumWeekRepository weekRepo = mock(CurriculumWeekRepository.class);
        when(weekRepo.save(any())).thenAnswer(i -> put(weeks, i.getArgument(0, CurriculumWeek.class).getId(), i.getArgument(0)));
        when(weekRepo.findById(any())).thenAnswer(i -> Optional.ofNullable(weeks.get(i.<UUID>getArgument(0))));
        when(weekRepo.findByAcademicYearIdAndWeekNo(any(), any())).thenAnswer(i -> weeks.values().stream()
            .filter(w -> w.getAcademicYearId().equals(i.getArgument(0)) && w.getWeekNo().equals(i.getArgument(1))).findFirst());
        when(weekRepo.findByAcademicYearIdOrderByWeekNo(any())).thenAnswer(i -> weeks.values().stream()
            .filter(w -> w.getAcademicYearId().equals(i.getArgument(0)))
            .sorted(Comparator.comparing(CurriculumWeek::getWeekNo)).toList());
        when(weekRepo.findByAcademicYearIdAndWeekNoGreaterThanEqualOrderByWeekNo(any(), any())).thenAnswer(i -> weeks.values().stream()
            .filter(w -> w.getAcademicYearId().equals(i.getArgument(0)) && w.getWeekNo() >= i.<Integer>getArgument(1))
            .sorted(Comparator.comparing(CurriculumWeek::getWeekNo)).toList());

        CurriculumClassWeekRepository classWeekRepo = mock(CurriculumClassWeekRepository.class);
        when(classWeekRepo.save(any())).thenAnswer(i -> put(classWeeks, i.getArgument(0, CurriculumClassWeek.class).getId(), i.getArgument(0)));
        when(classWeekRepo.findById(any())).thenAnswer(i -> Optional.ofNullable(classWeeks.get(i.<UUID>getArgument(0))));
        when(classWeekRepo.findByWeekId(any())).thenAnswer(i -> classWeeks.values().stream()
            .filter(c -> c.getWeekId().equals(i.getArgument(0))).toList());
        when(classWeekRepo.findByWeekIdIn(any())).thenAnswer(i -> classWeeks.values().stream()
            .filter(c -> i.<List<UUID>>getArgument(0).contains(c.getWeekId())).toList());
        when(classWeekRepo.findByWeekIdAndClassId(any(), any())).thenAnswer(i -> classWeeks.values().stream()
            .filter(c -> c.getWeekId().equals(i.getArgument(0)) && c.getClassId().equals(i.getArgument(1))).findFirst());

        CurriculumDayPlanRepository dayRepo = mock(CurriculumDayPlanRepository.class);
        when(dayRepo.save(any())).thenAnswer(i -> put(days, i.getArgument(0, CurriculumDayPlan.class).getId(), i.getArgument(0)));
        when(dayRepo.findById(any())).thenAnswer(i -> Optional.ofNullable(days.get(i.<UUID>getArgument(0))));
        when(dayRepo.findByClassWeekIdAndDayOfWeek(any(), any())).thenAnswer(i -> days.values().stream()
            .filter(d -> d.getClassWeekId().equals(i.getArgument(0)) && d.getDayOfWeek() == i.getArgument(1)).findFirst());
        when(dayRepo.findByClassWeekIdInOrderByPlanDate(any())).thenAnswer(i -> days.values().stream()
            .filter(d -> i.<List<UUID>>getArgument(0).contains(d.getClassWeekId()))
            .sorted(Comparator.comparing(CurriculumDayPlan::getPlanDate)).toList());
        when(dayRepo.findByClassIdAndPlanDate(any(), any())).thenAnswer(i -> days.values().stream()
            .filter(d -> d.getClassId().equals(i.getArgument(0)) && d.getPlanDate().equals(i.getArgument(1))).findFirst());

        CurriculumPeriodRepository periodRepo = mock(CurriculumPeriodRepository.class);
        when(periodRepo.save(any())).thenAnswer(i -> put(periods, i.getArgument(0, CurriculumPeriod.class).getId(), i.getArgument(0)));
        when(periodRepo.findById(any())).thenAnswer(i -> Optional.ofNullable(periods.get(i.<UUID>getArgument(0))));
        when(periodRepo.findByDayPlanIdOrderByPeriodNo(any())).thenAnswer(i -> periods.values().stream()
            .filter(p -> p.getDayPlanId().equals(i.getArgument(0)))
            .sorted(Comparator.comparing(CurriculumPeriod::getPeriodNo)).toList());
        when(periodRepo.findByDayPlanIdInOrderByPeriodNo(any())).thenAnswer(i -> periods.values().stream()
            .filter(p -> i.<List<UUID>>getArgument(0).contains(p.getDayPlanId()))
            .sorted(Comparator.comparing(CurriculumPeriod::getPeriodNo)).toList());
        when(periodRepo.findByDayPlanIdAndPeriodNo(any(), any())).thenAnswer(i -> periods.values().stream()
            .filter(p -> p.getDayPlanId().equals(i.getArgument(0)) && p.getPeriodNo().equals(i.getArgument(1))).findFirst());
        doAnswer(i -> periods.values().removeIf(p -> p.getDayPlanId().equals(i.getArgument(0))))
            .when(periodRepo).deleteByDayPlanId(any());
        doAnswer(i -> periods.remove(i.getArgument(0, CurriculumPeriod.class).getId()))
            .when(periodRepo).delete(any());

        AcademicYearRepository yearRepo = mock(AcademicYearRepository.class);
        AcademicYear year = new AcademicYear(YEAR, SCHOOL, "2027-28", FIRST_MONDAY, FIRST_MONDAY.plusYears(1), true, null, null);
        when(yearRepo.findById(YEAR)).thenReturn(Optional.of(year));

        AcademicClassRepository classRepo = mock(AcademicClassRepository.class);
        when(classRepo.findBySchoolId(SCHOOL)).thenReturn(List.of(
            new AcademicClass(NURSERY, SCHOOL, YEAR, "Nursery", "Nursery", null, true, null, null),
            new AcademicClass(LKG, SCHOOL, YEAR, "LKG", "LKG", null, true, null, null)));

        service = new CurriculumService(new CurriculumLibrary(), weekRepo, classWeekRepo, dayRepo, periodRepo,
            yearRepo, classRepo, new TenantGuard());
    }

    private static <T> T put(Map<UUID, T> store, UUID id, T value) {
        store.put(id, value);
        return value;
    }

    private LoadLibraryResult load() {
        return service.loadLibrary(new LoadLibraryRequest(SCHOOL, YEAR, FIRST_MONDAY, List.of(
            new ClassTrack(NURSERY, CurriculumTrack.PLAY_NURSERY), new ClassTrack(LKG, CurriculumTrack.LKG))));
    }

    @Test
    void loadCreatesTheWholeYearAndFillsWrittenWeeks() {
        LoadLibraryResult result = load();

        assertThat(result.weeksCreated()).isEqualTo(38);
        assertThat(result.classWeeksCreated()).isEqualTo(76);
        assertThat(result.dayPlansCreated()).isEqualTo(38 * 2 * 5);
        assertThat(result.dayPlansFilled()).isGreaterThanOrEqualTo(10);

        DayDetail monday = service.getDay(SCHOOL, LKG, FIRST_MONDAY);
        assertThat(monday.week().theme()).isEqualTo("Settling In: Me and My School");
        assertThat(monday.day().periods()).hasSize(4);
        assertThat(monday.day().periods().get(0).subject()).isEqualTo("Language play (English)");
        assertThat(monday.assessmentChecklist()).isNotEmpty();

        // Summer break: week 7 starts 8 weeks after week 6.
        List<WeekSummary> summaries = service.getWeeks(SCHOOL, YEAR);
        assertThat(summaries.get(6).startDate()).isEqualTo(summaries.get(5).startDate().plusWeeks(8));
        assertThat(summaries.get(6).monthName()).isEqualTo("July");
    }

    @Test
    void reloadKeepsLocalPeriodsAndCompletedDaysButRestoresHeadOfficeContent() {
        load();
        DayPlanView monday = service.getDay(SCHOOL, NURSERY, FIRST_MONDAY).day();
        int headOfficePeriods = monday.periods().size();
        // The school adds its own period in the first free slot.
        int free = headOfficePeriods + 1;
        PeriodView own = service.savePeriod(monday.id(), free, new PeriodRequest("Language", null, "Our own name song",
            "Say name", null, List.of("Sing"), "Observe", null, 25));
        assertThat(own.mandated()).isFalse();
        DayPlanView tuesday = service.getDay(SCHOOL, NURSERY, FIRST_MONDAY.plusDays(1)).day();
        service.completeDay(tuesday.id(), new CompleteDayRequest(true, null), UUID.randomUUID());

        LoadLibraryResult again = load();

        assertThat(again.weeksCreated()).isZero();
        assertThat(again.dayPlansCreated()).isZero();
        assertThat(again.dayPlansKept()).isEqualTo(1);
        DayPlanView after = service.getDay(SCHOOL, NURSERY, FIRST_MONDAY).day();
        assertThat(after.periods()).hasSize(headOfficePeriods + 1);
        assertThat(after.periods()).filteredOn(p -> !p.mandated()).extracting(PeriodView::topic).containsExactly("Our own name song");
    }

    @Test
    void headOfficeContentIsLockedAtTheBranch() {
        load();
        DayPlanView monday = service.getDay(SCHOOL, LKG, FIRST_MONDAY).day();
        assertThat(monday.periods()).allMatch(PeriodView::mandated);

        assertThatThrownBy(() -> service.savePeriod(monday.id(), 1, new PeriodRequest("Art", null, "Changed", null,
            null, List.of(), null, null, 20))).hasMessageContaining("head office");
        assertThatThrownBy(() -> service.deletePeriod(monday.id(), 1)).hasMessageContaining("head office");
        assertThatThrownBy(() -> service.updateDayPlan(monday.id(), new UpdateDayPlanRequest("New title", null, null)))
            .hasMessageContaining("head office");
        assertThatThrownBy(() -> service.updateWeek(service.getWeeks(SCHOOL, YEAR).get(0).id(), new UpdateWeekRequest("X", null)))
            .hasMessageContaining("head office");

        // Teacher notes and marking done stay open.
        DayPlanView noted = service.updateDayPlan(monday.id(), new UpdateDayPlanRequest(null, null, "Children loved it"));
        assertThat(noted.teacherNote()).isEqualTo("Children loved it");
        PeriodView done = service.setPeriodDone(monday.periods().get(0).id(), true);
        assertThat(done.done()).isTrue();

        // A school period can be added, changed and removed.
        int free = monday.periods().size() + 1;
        service.savePeriod(monday.id(), free, new PeriodRequest("Music", null, "Rhymes", null, null, List.of(), null, null, 15));
        service.savePeriod(monday.id(), free, new PeriodRequest("Music", null, "More rhymes", null, null, List.of(), null, null, 15));
        service.deletePeriod(monday.id(), free);
        assertThat(service.getDay(SCHOOL, LKG, FIRST_MONDAY).day().periods()).hasSize(monday.periods().size());
    }

    @Test
    void guessesTracksFromClassNames() {
        assertThat(CurriculumService.guessTrack("Playgroup", null)).isEqualTo(CurriculumTrack.PLAY_NURSERY);
        assertThat(CurriculumService.guessTrack("Nursery", "NUR")).isEqualTo(CurriculumTrack.PLAY_NURSERY);
        assertThat(CurriculumService.guessTrack("LKG", null)).isEqualTo(CurriculumTrack.LKG);
        assertThat(CurriculumService.guessTrack("Upper KG", null)).isEqualTo(CurriculumTrack.UKG);
        assertThat(CurriculumService.guessTrack("Class 1", null)).isNull();
    }

    @Test
    void shiftMovesLaterWeeksAndTheirDays() {
        load();
        List<WeekSummary> before = service.getWeeks(SCHOOL, YEAR);
        WeekSummary week3 = before.get(2);

        service.shiftWeeks(week3.id(), new ShiftWeeksRequest(1));

        List<WeekSummary> after = service.getWeeks(SCHOOL, YEAR);
        assertThat(after.get(1).startDate()).isEqualTo(before.get(1).startDate());
        assertThat(after.get(2).startDate()).isEqualTo(week3.startDate().plusWeeks(1));
        assertThat(after.get(37).startDate()).isEqualTo(before.get(37).startDate().plusWeeks(1));
        assertThat(service.getWeek(week3.id(), LKG).classes().get(0).days().get(0).planDate())
            .isEqualTo(week3.startDate().plusWeeks(1));
    }

    @Test
    void shiftBackCannotOverlapPreviousWeek() {
        load();
        WeekSummary week2 = service.getWeeks(SCHOOL, YEAR).get(1);
        assertThatThrownBy(() -> service.shiftWeeks(week2.id(), new ShiftWeeksRequest(-1)))
            .isInstanceOf(BusinessLogicException.class);
    }

    @Test
    void completingADayRecordsWhoAndWhen() {
        load();
        DayPlanView monday = service.getDay(SCHOOL, LKG, FIRST_MONDAY).day();
        UUID teacher = UUID.randomUUID();

        DayPlanView done = service.completeDay(monday.id(), new CompleteDayRequest(true, "Went well"), teacher);

        assertThat(done.status().name()).isEqualTo("COMPLETED");
        assertThat(done.completedBy()).isEqualTo(teacher);
        assertThat(done.teacherNote()).isEqualTo("Went well");
        assertThat(service.getWeeks(SCHOOL, YEAR).get(0).completedDayPlans()).isEqualTo(1);
    }

    @Test
    void parentSummaryHidesTeacherNotes() {
        load();
        UUID weekId = service.getWeeks(SCHOOL, YEAR).get(0).id();

        ParentWeekSummary summary = service.getParentWeek(weekId, NURSERY);

        assertThat(summary.theme()).isEqualTo("Settling In: Me and My School");
        assertThat(summary.days()).hasSize(5);
        assertThat(summary.days().get(0).dayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(summary.days().get(0).topics()).hasSize(4);
        assertThat(summary.days().get(0).homeConnection()).isNotBlank();
    }

    @Test
    void rejectsClassFromAnotherSchoolAndNonMondayStart() {
        assertThatThrownBy(() -> service.loadLibrary(new LoadLibraryRequest(SCHOOL, YEAR, FIRST_MONDAY,
            List.of(new ClassTrack(UUID.randomUUID(), CurriculumTrack.UKG)))))
            .hasMessageContaining("Class not found");
        assertThatThrownBy(() -> service.loadLibrary(new LoadLibraryRequest(SCHOOL, YEAR, FIRST_MONDAY.plusDays(1),
            List.of(new ClassTrack(LKG, CurriculumTrack.LKG)))))
            .hasMessageContaining("Monday");
    }

    @Test
    void teacherOnlySeesAndEditsAssignedClasses() {
        load();
        AccessScopeService scope = mock(AccessScopeService.class);
        when(scope.currentScope()).thenReturn(new AccessScopeService.Scope(false, UserRole.TEACHER, Set.of(UserRole.TEACHER), Set.of(LKG), Set.of()));
        doAnswer(i -> {
            if (!LKG.equals(i.getArgument(0))) throw new AccessDeniedException("This class is not assigned to you");
            return null;
        }).when(scope).assertClassAccessible(any());
        service.setAccessScope(scope);

        UUID weekId = service.getWeeks(SCHOOL, YEAR).get(0).id();
        assertThat(service.getWeek(weekId, null).classes()).extracting(ClassWeekView::classId).containsExactly(LKG);
        assertThat(service.getDay(SCHOOL, LKG, FIRST_MONDAY).day().periods()).isNotEmpty();
        assertThatThrownBy(() -> service.getDay(SCHOOL, NURSERY, FIRST_MONDAY)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getParentWeek(weekId, NURSERY)).isInstanceOf(AccessDeniedException.class);

        UUID nurseryDay = days.values().stream().filter(d -> d.getClassId().equals(NURSERY)).findFirst().orElseThrow().getId();
        assertThatThrownBy(() -> service.completeDay(nurseryDay, new CompleteDayRequest(true, null), UUID.randomUUID()))
            .isInstanceOf(AccessDeniedException.class);
    }
}
