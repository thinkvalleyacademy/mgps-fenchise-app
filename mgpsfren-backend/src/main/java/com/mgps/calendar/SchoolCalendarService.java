package com.mgps.calendar;

import com.mgps.audit.ActivityLogService;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.tenant.TenantGuard;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The school's holiday and term calendar: weekly days off plus holidays, breaks and terms.
 * Attendance, staff attendance, the curriculum and the parent view all ask this service whether
 * the school is open on a day, so every screen agrees.
 */
@Service
@Transactional
public class SchoolCalendarService {

    static final int MAX_RANGE_DAYS = 400;
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    /** Same-date-every-year holidays offered as a one-click start. Festivals that move with the moon are added by the school. */
    static final List<FixedHoliday> NATIONAL_HOLIDAYS = List.of(
        new FixedHoliday(1, 26, "Republic Day"),
        new FixedHoliday(4, 14, "Dr. Ambedkar Jayanti"),
        new FixedHoliday(8, 15, "Independence Day"),
        new FixedHoliday(10, 2, "Gandhi Jayanti"),
        new FixedHoliday(12, 25, "Christmas"));

    record FixedHoliday(int month, int day, String title) {
    }

    /** One day as the whole app should treat it. */
    public record DayInfo(LocalDate date, boolean open, CalendarEventKind kind, String reason, String term) {
    }

    public record EventView(UUID id, CalendarEventKind kind, String title, LocalDate startDate, LocalDate endDate,
                            int days, boolean closesSchool) {
    }

    public record CalendarView(List<DayOfWeek> weeklyOff, List<EventView> events, List<DayInfo> days) {
    }

    public record EventRequest(UUID schoolId, CalendarEventKind kind, String title, LocalDate startDate, LocalDate endDate) {
    }

    public record WeeklyOffRequest(UUID schoolId, List<DayOfWeek> days) {
    }

    public record QuickAddResult(int added, int skipped, List<EventView> events) {
    }

    private final SchoolCalendarEventRepository eventRepository;
    private final SchoolCalendarSettingsRepository settingsRepository;
    private final TenantGuard tenantGuard;

    @Autowired(required = false)
    private ActivityLogService activityLog;
    // Head-office logins work on the head-office database: reads must switch to the branch's own.
    @Autowired(required = false)
    private com.mgps.tenant.TenantExecutionService tenantExecution;
    @Autowired(required = false)
    private com.mgps.school.repository.SchoolRepository schoolRepository;

    public SchoolCalendarService(SchoolCalendarEventRepository eventRepository,
                                 SchoolCalendarSettingsRepository settingsRepository,
                                 TenantGuard tenantGuard) {
        this.eventRepository = eventRepository;
        this.settingsRepository = settingsRepository;
        this.tenantGuard = tenantGuard;
    }

    // ---------------------------------------------------------------- reads

    @Transactional(readOnly = true)
    public CalendarView calendar(UUID schoolId, LocalDate from, LocalDate to) {
        checkRange(schoolId, from, to);
        List<SchoolCalendarEvent> events = events(schoolId, from, to);
        Set<DayOfWeek> off = weeklyOff(schoolId);
        List<DayInfo> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            days.add(info(d, off, events));
        }
        return new CalendarView(sorted(off), events.stream().map(SchoolCalendarService::view).toList(), days);
    }

    @Transactional(readOnly = true)
    public DayInfo day(UUID schoolId, LocalDate date) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return info(date, weeklyOff(schoolId), events(schoolId, date, date));
    }

    /** Closed days in a range, keyed by date (open days are left out). */
    @Transactional(readOnly = true)
    public Map<LocalDate, DayInfo> closedDays(UUID schoolId, LocalDate from, LocalDate to) {
        if (schoolId == null || from == null || to == null || to.isBefore(from)) {
            return Map.of();
        }
        List<SchoolCalendarEvent> events = events(schoolId, from, to);
        Set<DayOfWeek> off = weeklyOff(schoolId);
        Map<LocalDate, DayInfo> result = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            DayInfo info = info(d, off, events);
            if (!info.open()) {
                result.put(d, info);
            }
        }
        return result;
    }

    /** Refuse an action (marking attendance and the like) on a day the school is closed. */
    @Transactional(readOnly = true)
    public void assertOpen(UUID schoolId, LocalDate date, String consequence) {
        if (schoolId == null || date == null) {
            return;
        }
        DayInfo info = info(date, weeklyOff(schoolId), events(schoolId, date, date));
        if (!info.open()) {
            throw new BusinessLogicException("School is closed on " + date.format(SHORT) + " (" + info.reason() + "). "
                + consequence);
        }
    }

    // ---------------------------------------------------------------- edits

    public EventView createEvent(EventRequest request) {
        validate(request);
        tenantGuard.assertSchoolAccessible(request.schoolId());
        SchoolCalendarEvent event = new SchoolCalendarEvent();
        event.setId(UUID.randomUUID());
        event.setSchoolId(request.schoolId());
        event.setCreatedBy(currentUserId());
        apply(event, request);
        event = eventRepository.save(event);
        audit(event.getSchoolId(), "CALENDAR_EVENT_ADDED", event);
        return view(event);
    }

    public EventView updateEvent(UUID eventId, EventRequest request) {
        validate(request);
        SchoolCalendarEvent event = accessibleEvent(eventId);
        apply(event, request);
        event = eventRepository.save(event);
        audit(event.getSchoolId(), "CALENDAR_EVENT_UPDATED", event);
        return view(event);
    }

    public void deleteEvent(UUID eventId) {
        SchoolCalendarEvent event = accessibleEvent(eventId);
        eventRepository.delete(event);
        audit(event.getSchoolId(), "CALENDAR_EVENT_DELETED", event);
    }

    public List<DayOfWeek> setWeeklyOff(WeeklyOffRequest request) {
        if (request == null || request.schoolId() == null) {
            throw new BusinessLogicException("schoolId is required");
        }
        tenantGuard.assertSchoolAccessible(request.schoolId());
        Set<DayOfWeek> days = request.days() == null || request.days().isEmpty()
            ? EnumSet.noneOf(DayOfWeek.class) : EnumSet.copyOf(request.days());
        if (days.size() > 3) {
            throw new BusinessLogicException("At most three weekly days off");
        }
        SchoolCalendarSettings settings = settingsRepository.findById(request.schoolId()).orElseGet(() -> {
            SchoolCalendarSettings s = new SchoolCalendarSettings();
            s.setSchoolId(request.schoolId());
            return s;
        });
        settings.setWeeklyOff(sorted(days).stream().map(DayOfWeek::name).collect(Collectors.joining(",")));
        settings.setUpdatedAt(LocalDateTime.now());
        settingsRepository.save(settings);
        if (activityLog != null) {
            activityLog.recordByCurrentUser(request.schoolId(), "CALENDAR_WEEKLY_OFF_SET", "CALENDAR", request.schoolId(),
                Map.of("weeklyOff", settings.getWeeklyOff()));
        }
        return sorted(days);
    }

    /** Add the fixed-date national holidays falling between {@code from} and {@code to}, skipping ones already there. */
    public QuickAddResult addNationalHolidays(UUID schoolId, LocalDate from, LocalDate to) {
        checkRange(schoolId, from, to);
        List<SchoolCalendarEvent> existing = events(schoolId, from, to);
        int added = 0, skipped = 0;
        List<EventView> created = new ArrayList<>();
        for (int year = from.getYear(); year <= to.getYear(); year++) {
            for (FixedHoliday h : NATIONAL_HOLIDAYS) {
                LocalDate date = LocalDate.of(year, h.month(), h.day());
                if (date.isBefore(from) || date.isAfter(to)) {
                    continue;
                }
                // Added even inside a break, so the day carries the holiday's name; skipped if a holiday is already there.
                boolean already = existing.stream().anyMatch(e -> e.getKind() == CalendarEventKind.HOLIDAY && e.covers(date));
                if (already) {
                    skipped++;
                    continue;
                }
                created.add(createEvent(new EventRequest(schoolId, CalendarEventKind.HOLIDAY, h.title(), date, date)));
                added++;
            }
        }
        return new QuickAddResult(added, skipped, created);
    }

    // ---------------------------------------------------------------- helpers

    static DayInfo info(LocalDate date, Set<DayOfWeek> weeklyOff, List<SchoolCalendarEvent> events) {
        String term = events.stream().filter(e -> e.getKind() == CalendarEventKind.TERM && e.covers(date))
            .map(SchoolCalendarEvent::getTitle).findFirst().orElse(null);
        // A holiday names the day better than the break it falls in, and both beat the weekly day off.
        for (CalendarEventKind kind : List.of(CalendarEventKind.HOLIDAY, CalendarEventKind.BREAK)) {
            for (SchoolCalendarEvent e : events) {
                if (e.getKind() == kind && e.covers(date)) {
                    return new DayInfo(date, false, kind, e.getTitle(), term);
                }
            }
        }
        if (weeklyOff.contains(date.getDayOfWeek())) {
            return new DayInfo(date, false, null, date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH), term);
        }
        // An event (sports day, PTM) leaves the school open but names the day.
        for (SchoolCalendarEvent e : events) {
            if (e.getKind() == CalendarEventKind.EVENT && e.covers(date)) {
                return new DayInfo(date, true, CalendarEventKind.EVENT, e.getTitle(), term);
            }
        }
        return new DayInfo(date, true, null, null, term);
    }

    private Set<DayOfWeek> weeklyOff(UUID schoolId) {
        return inSchool(schoolId, () -> settingsRepository.findById(schoolId)
            .map(s -> parseDays(s.getWeeklyOff()))
            .orElse(EnumSet.of(DayOfWeek.SUNDAY)));
    }

    static Set<DayOfWeek> parseDays(String value) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        if (value != null && !value.isBlank()) {
            Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .forEach(s -> days.add(DayOfWeek.valueOf(s)));
        }
        return days;
    }

    private List<SchoolCalendarEvent> events(UUID schoolId, LocalDate from, LocalDate to) {
        return inSchool(schoolId, () ->
            eventRepository.findBySchoolIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDate(schoolId, to, from));
    }

    /**
     * Runs a read in the branch's own database. Branch users are already there; head-office
     * users are on the head-office database, where no calendar exists, so without this every
     * day looked open to them, holidays included.
     */
    private <T> T inSchool(UUID schoolId, java.util.function.Supplier<T> read) {
        if (com.mgps.tenant.TenantContext.isSet() || tenantExecution == null || schoolRepository == null || schoolId == null) {
            return read.get();
        }
        return tenantExecution.inMaster(() -> schoolRepository.findById(schoolId))
            .map(school -> tenantExecution.inTenant(school, read))
            .orElseGet(read);
    }

    private void checkRange(UUID schoolId, LocalDate from, LocalDate to) {
        if (schoolId == null || from == null || to == null) {
            throw new BusinessLogicException("schoolId, from and to are required");
        }
        if (to.isBefore(from)) {
            throw new BusinessLogicException("from must be on or before to");
        }
        if (from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new BusinessLogicException("Ask for at most about a year at a time");
        }
        tenantGuard.assertSchoolAccessible(schoolId);
    }

    private static void validate(EventRequest request) {
        if (request == null || request.schoolId() == null || request.kind() == null
            || request.startDate() == null || request.title() == null || request.title().isBlank()) {
            throw new BusinessLogicException("schoolId, kind, title and startDate are required");
        }
        LocalDate end = request.endDate() != null ? request.endDate() : request.startDate();
        if (end.isBefore(request.startDate())) {
            throw new BusinessLogicException("The last day can't be before the first day");
        }
        if (request.startDate().plusDays(MAX_RANGE_DAYS).isBefore(end)) {
            throw new BusinessLogicException("An entry can cover at most about a year");
        }
    }

    private static void apply(SchoolCalendarEvent event, EventRequest request) {
        event.setKind(request.kind());
        event.setTitle(request.title().trim());
        event.setStartDate(request.startDate());
        event.setEndDate(request.endDate() != null ? request.endDate() : request.startDate());
    }

    private SchoolCalendarEvent accessibleEvent(UUID eventId) {
        SchoolCalendarEvent event = eventRepository.findById(eventId)
            .orElseThrow(() -> new ResourceNotFoundException("Calendar entry not found"));
        tenantGuard.assertSchoolAccessible(event.getSchoolId());
        return event;
    }

    static EventView view(SchoolCalendarEvent e) {
        return new EventView(e.getId(), e.getKind(), e.getTitle(), e.getStartDate(), e.getEndDate(),
            (int) (e.getEndDate().toEpochDay() - e.getStartDate().toEpochDay()) + 1, e.getKind().closesSchool());
    }

    private static List<DayOfWeek> sorted(Set<DayOfWeek> days) {
        return days.stream().sorted().toList();
    }

    private void audit(UUID schoolId, String action, SchoolCalendarEvent event) {
        if (activityLog != null) {
            activityLog.recordByCurrentUser(schoolId, action, "CALENDAR_EVENT", event.getId(), Map.of(
                "kind", event.getKind().name(), "title", event.getTitle(),
                "start", event.getStartDate().toString(), "end", event.getEndDate().toString()));
        }
    }

    private static UUID currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof AuthenticatedUser user ? user.getUserId() : null;
    }
}
