package com.mgps.calendar;

import com.mgps.calendar.SchoolCalendarService.*;
import com.mgps.common.dto.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The school's holiday and term calendar. Everyone signed in to the school can read it;
 * school admins and principals (ACADEMIC_MANAGE) change it.
 */
@RestController
@RequestMapping("/calendar")
public class SchoolCalendarController {

    private final SchoolCalendarService service;

    public SchoolCalendarController(SchoolCalendarService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<CalendarView>> calendar(@RequestParam UUID schoolId,
                                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(service.calendar(schoolId, from, to), "Calendar retrieved"));
    }

    @GetMapping("/day")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<DayInfo>> day(@RequestParam UUID schoolId,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(ApiResponse.success(service.day(schoolId, date != null ? date : LocalDate.now()), "Day retrieved"));
    }

    @PostMapping("/events")
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<EventView>> create(@RequestBody EventRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.createEvent(request), "Added to the calendar"));
    }

    @PutMapping("/events/{eventId}")
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<EventView>> update(@PathVariable UUID eventId, @RequestBody EventRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateEvent(eventId, request), "Calendar entry updated"));
    }

    @DeleteMapping("/events/{eventId}")
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID eventId) {
        service.deleteEvent(eventId);
        return ResponseEntity.ok(ApiResponse.success(null, "Calendar entry removed"));
    }

    @PutMapping("/weekly-off")
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<List<DayOfWeek>>> weeklyOff(@RequestBody WeeklyOffRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.setWeeklyOff(request), "Weekly days off saved"));
    }

    @PostMapping("/national-holidays")
    @PreAuthorize("hasAuthority('ACADEMIC_MANAGE')")
    public ResponseEntity<ApiResponse<QuickAddResult>> nationalHolidays(@RequestParam UUID schoolId,
                                                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(service.addNationalHolidays(schoolId, from, to), "National holidays added"));
    }
}
