package com.mgps.calendar;

import com.mgps.calendar.SchoolCalendarService.DayInfo;
import com.mgps.calendar.SchoolCalendarService.EventRequest;
import com.mgps.calendar.SchoolCalendarService.WeeklyOffRequest;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SchoolCalendarServiceTest {

    private static final UUID SCHOOL = UUID.randomUUID();
    private final List<SchoolCalendarEvent> events = new ArrayList<>();
    private final Map<UUID, SchoolCalendarSettings> settings = new HashMap<>();
    private SchoolCalendarService service;

    @BeforeEach
    void setUp() {
        SchoolCalendarEventRepository eventRepo = mock(SchoolCalendarEventRepository.class);
        when(eventRepo.save(any())).thenAnswer(i -> {
            SchoolCalendarEvent e = i.getArgument(0);
            events.removeIf(x -> x.getId().equals(e.getId()));
            events.add(e);
            return e;
        });
        when(eventRepo.findBySchoolIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDate(any(), any(), any()))
            .thenAnswer(i -> events.stream()
                .filter(e -> e.getSchoolId().equals(i.getArgument(0))
                    && !e.getStartDate().isAfter(i.getArgument(1)) && !e.getEndDate().isBefore(i.getArgument(2)))
                .toList());
        SchoolCalendarSettingsRepository settingsRepo = mock(SchoolCalendarSettingsRepository.class);
        when(settingsRepo.findById(any())).thenAnswer(i -> Optional.ofNullable(settings.get(i.<UUID>getArgument(0))));
        when(settingsRepo.save(any())).thenAnswer(i -> {
            SchoolCalendarSettings s = i.getArgument(0);
            settings.put(s.getSchoolId(), s);
            return s;
        });
        service = new SchoolCalendarService(eventRepo, settingsRepo, new TenantGuard());
    }

    private void add(CalendarEventKind kind, String title, String from, String to) {
        service.createEvent(new EventRequest(SCHOOL, kind, title, LocalDate.parse(from), LocalDate.parse(to)));
    }

    @Test
    void sundaysAreClosedByDefaultAndWeekdaysOpen() {
        DayInfo sunday = service.day(SCHOOL, LocalDate.of(2026, 12, 20));
        assertThat(sunday.open()).isFalse();
        assertThat(sunday.reason()).isEqualTo("Sunday");
        assertThat(service.day(SCHOOL, LocalDate.of(2026, 12, 19)).open()).isTrue();
    }

    @Test
    void holidaysAndBreaksCloseTheSchoolAndHolidayNamesWin() {
        add(CalendarEventKind.BREAK, "Winter break", "2026-12-21", "2027-01-02");
        add(CalendarEventKind.HOLIDAY, "Christmas", "2026-12-25", "2026-12-25");
        add(CalendarEventKind.TERM, "Term 2", "2026-10-01", "2027-03-31");

        DayInfo monday = service.day(SCHOOL, LocalDate.of(2026, 12, 21));
        assertThat(monday.open()).isFalse();
        assertThat(monday.reason()).isEqualTo("Winter break");
        assertThat(monday.term()).isEqualTo("Term 2");
        assertThat(service.day(SCHOOL, LocalDate.of(2026, 12, 25)).reason()).isEqualTo("Christmas");
        DayInfo termDay = service.day(SCHOOL, LocalDate.of(2027, 1, 4));
        assertThat(termDay.open()).isTrue();
        assertThat(termDay.term()).isEqualTo("Term 2");

        assertThat(service.closedDays(SCHOOL, LocalDate.of(2026, 12, 19), LocalDate.of(2027, 1, 4)))
            .hasSize(15) // Sunday 20 Dec, the break 21 Dec to 2 Jan (13 days), Sunday 3 Jan
            .doesNotContainKey(LocalDate.of(2027, 1, 4));
    }

    @Test
    void assertOpenRefusesClosedDays() {
        add(CalendarEventKind.HOLIDAY, "Diwali", "2026-11-09", "2026-11-09");
        assertThatThrownBy(() -> service.assertOpen(SCHOOL, LocalDate.of(2026, 11, 9), "Attendance isn't taken on closed days."))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("Diwali").hasMessageContaining("Attendance");
        assertThatCode(() -> service.assertOpen(SCHOOL, LocalDate.of(2026, 11, 10), "x")).doesNotThrowAnyException();
    }

    @Test
    void weeklyOffCanIncludeSaturday() {
        service.setWeeklyOff(new WeeklyOffRequest(SCHOOL, List.of(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)));
        assertThat(service.day(SCHOOL, LocalDate.of(2026, 12, 19)).open()).isFalse();
        assertThat(service.day(SCHOOL, LocalDate.of(2026, 12, 19)).reason()).isEqualTo("Saturday");
    }

    @Test
    void nationalHolidaysAreAddedOnceAndRespectTheRange() {
        var first = service.addNationalHolidays(SCHOOL, LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31));
        assertThat(first.added()).isEqualTo(5);
        var again = service.addNationalHolidays(SCHOOL, LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31));
        assertThat(again.added()).isZero();
        assertThat(again.skipped()).isEqualTo(5);
        assertThat(service.day(SCHOOL, LocalDate.of(2027, 1, 26)).reason()).isEqualTo("Republic Day");
    }

    @Test
    void rejectsBackwardsDates() {
        assertThatThrownBy(() -> add(CalendarEventKind.BREAK, "Oops", "2026-12-10", "2026-12-01"))
            .isInstanceOf(BusinessLogicException.class);
    }
}
