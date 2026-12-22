package com.mgps.curriculum.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.curriculum.dto.CurriculumDtos.*;
import com.mgps.curriculum.service.CurriculumService;
import com.mgps.user.security.AuthenticatedUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Daily class-wise curriculum (Academic Planner) at a branch.
 * Reads need CURRICULUM_VIEW; adding the school's own periods, notes and marking days done needs
 * CURRICULUM_MANAGE; loading head office's curriculum and moving weeks is for school admins and principals.
 * Head-office content itself is locked here (see {@link CurriculumService}); head office edits it through
 * {@link HeadOfficeCurriculumController}.
 */
@RestController
@RequestMapping("/curriculum")
public class CurriculumController {

    private static final String ADMIN = "hasAnyRole('SUPER_ADMIN', 'SCHOOL_ADMIN', 'PRINCIPAL')";

    private final CurriculumService service;

    public CurriculumController(CurriculumService service) {
        this.service = service;
    }

    @GetMapping("/library")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW')")
    public ResponseEntity<ApiResponse<LibrarySummary>> library(@RequestParam(required = false) UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.getLibrary(schoolId), "Curriculum library retrieved"));
    }

    @PostMapping("/load")
    @PreAuthorize(ADMIN)
    public ResponseEntity<ApiResponse<LoadLibraryResult>> load(@RequestBody LoadLibraryRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.loadLibrary(request), "Curriculum loaded"));
    }

    @GetMapping("/weeks")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW')")
    public ResponseEntity<ApiResponse<List<WeekSummary>>> weeks(@RequestParam UUID schoolId,
                                                                @RequestParam UUID academicYearId) {
        return ResponseEntity.ok(ApiResponse.success(service.getWeeks(schoolId, academicYearId), "Weeks retrieved"));
    }

    /** Weeks of the school's active session; parents use this so they never pick a session. */
    @GetMapping("/weeks/current-session")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW')")
    public ResponseEntity<ApiResponse<List<WeekSummary>>> currentSessionWeeks(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.getCurrentYearWeeks(schoolId), "Weeks retrieved"));
    }

    @GetMapping("/weeks/{weekId}")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW') and (!hasRole('PARENT') or hasAnyRole('TEACHER', 'SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN'))")
    public ResponseEntity<ApiResponse<WeekDetail>> week(@PathVariable UUID weekId,
                                                        @RequestParam(required = false) UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(service.getWeek(weekId, classId), "Week retrieved"));
    }

    @GetMapping("/version")
    @PreAuthorize(ADMIN)
    public ResponseEntity<ApiResponse<CurriculumVersion>> version(@RequestParam UUID schoolId, @RequestParam UUID academicYearId) {
        return ResponseEntity.ok(ApiResponse.success(service.version(schoolId, academicYearId), "OK"));
    }

    @PutMapping("/weeks/{weekId}/parent-visibility")
    @PreAuthorize(ADMIN)
    public ResponseEntity<ApiResponse<WeekSummary>> parentVisibility(@PathVariable UUID weekId, @RequestBody ParentVisibilityRequest body) {
        return ResponseEntity.ok(ApiResponse.success(service.setParentVisibility(weekId, body.hidden()),
            body.hidden() ? "Hidden from parents" : "Shown to parents"));
    }

    @GetMapping("/weeks/{weekId}/parent-summary")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW')")
    public ResponseEntity<ApiResponse<ParentWeekSummary>> parentSummary(@PathVariable UUID weekId,
                                                                        @RequestParam UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(service.getParentWeek(weekId, classId), "Week summary retrieved"));
    }

    @GetMapping("/day")
    @PreAuthorize("hasAuthority('CURRICULUM_VIEW') and (!hasRole('PARENT') or hasAnyRole('TEACHER', 'SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN'))")
    public ResponseEntity<ApiResponse<DayDetail>> day(@RequestParam UUID schoolId,
                                                      @RequestParam UUID classId,
                                                      @RequestParam(required = false)
                                                      @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now();
        return ResponseEntity.ok(ApiResponse.success(service.getDay(schoolId, classId, target), "Day plan retrieved"));
    }

    @PutMapping("/weeks/{weekId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<WeekSummary>> updateWeek(@PathVariable UUID weekId,
                                                               @RequestBody UpdateWeekRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateWeek(weekId, request), "Week updated"));
    }

    @PostMapping("/weeks/{weekId}/shift")
    @PreAuthorize(ADMIN)
    public ResponseEntity<ApiResponse<List<WeekSummary>>> shift(@PathVariable UUID weekId,
                                                                @RequestBody ShiftWeeksRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.shiftWeeks(weekId, request), "Weeks moved"));
    }

    @PutMapping("/class-weeks/{classWeekId}")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<ClassWeekView>> updateClassWeek(@PathVariable UUID classWeekId,
                                                                      @RequestBody UpdateClassWeekRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateClassWeek(classWeekId, request), "Class week updated"));
    }

    @PutMapping("/days/{dayPlanId}")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<DayPlanView>> updateDay(@PathVariable UUID dayPlanId,
                                                              @RequestBody UpdateDayPlanRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateDayPlan(dayPlanId, request), "Day plan updated"));
    }

    @PostMapping("/days/{dayPlanId}/complete")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<DayPlanView>> completeDay(@PathVariable UUID dayPlanId,
                                                                @RequestBody CompleteDayRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.completeDay(dayPlanId, request, currentUserId()),
            request.completed() ? "Day marked complete" : "Day reopened"));
    }

    @PutMapping("/days/{dayPlanId}/periods/{periodNo}")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<PeriodView>> savePeriod(@PathVariable UUID dayPlanId,
                                                              @PathVariable int periodNo,
                                                              @RequestBody PeriodRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.savePeriod(dayPlanId, periodNo, request), "Period saved"));
    }

    @DeleteMapping("/days/{dayPlanId}/periods/{periodNo}")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<Void>> deletePeriod(@PathVariable UUID dayPlanId, @PathVariable int periodNo) {
        service.deletePeriod(dayPlanId, periodNo);
        return ResponseEntity.ok(ApiResponse.success(null, "Period deleted"));
    }

    @PatchMapping("/periods/{periodId}/done")
    @PreAuthorize("hasAuthority('CURRICULUM_MANAGE')")
    public ResponseEntity<ApiResponse<PeriodView>> periodDone(@PathVariable UUID periodId,
                                                              @RequestBody DoneRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.setPeriodDone(periodId, request.done()), "Period updated"));
    }

    private UUID currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser principal) {
            return principal.getUserId();
        }
        return null;
    }
}
