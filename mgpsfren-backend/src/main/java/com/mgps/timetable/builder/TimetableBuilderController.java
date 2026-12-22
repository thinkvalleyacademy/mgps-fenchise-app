package com.mgps.timetable.builder;

import com.mgps.common.dto.ApiResponse;
import com.mgps.timetable.builder.TimetableRules.SlotInput;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The period-grid timetable (#59). Head teachers build it; staff read any grid; parents read their children's. */
@RestController
@RequestMapping("/timetable")
public class TimetableBuilderController {
    private static final String MANAGE = "hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL')";
    private static final String STAFF = "hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL', 'TEACHER', 'STAFF', 'ACCOUNTANT')";
    private final TimetableBuilderService service;

    public TimetableBuilderController(TimetableBuilderService service) {
        this.service = service;
    }

    private static ResponseEntity<ApiResponse<?>> ok(Object o) {
        return ResponseEntity.ok(ApiResponse.success(o, "OK"));
    }

    @GetMapping("/setup")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> setup() { return ok(service.setup()); }

    public record SlotBody(UUID id, String label, LocalTime start, LocalTime end, String kind) {}

    @PutMapping("/slots")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> slots(@RequestBody List<SlotBody> body) {
        return ok(service.saveSlots(body == null ? List.of() : body.stream().map(b -> new SlotInput(b.id(), b.label(), b.start(), b.end(), b.kind())).toList()));
    }

    @PostMapping("/slots/play-school-day")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> playSchoolDay() { return ok(service.usePlaySchoolDay()); }

    @PutMapping("/days")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> days(@RequestBody List<Integer> days) { return ok(service.saveDays(days)); }

    @GetMapping("/sections/{sectionId}")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> section(@PathVariable UUID sectionId,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf) {
        return ok(service.sectionGrid(sectionId, weekOf));
    }

    @GetMapping("/teachers/{teacherId}")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> teacher(@PathVariable UUID teacherId,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf) {
        return ok(service.teacherGrid(teacherId, weekOf));
    }

    @GetMapping("/mine")
    public ResponseEntity<ApiResponse<?>> mine(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekOf) {
        return ok(service.mine(weekOf));
    }

    @PutMapping("/sections/{sectionId}/cells")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> cell(@PathVariable UUID sectionId, @RequestBody TimetableBuilderService.CellInput body) {
        return ok(service.saveCell(sectionId, body));
    }

    @DeleteMapping("/lessons/{id}")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> deleteLesson(@PathVariable UUID id) {
        service.deleteLesson(id);
        return ok(Map.of("deleted", id));
    }

    @DeleteMapping("/sections/{sectionId}/lessons")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> clear(@PathVariable UUID sectionId) { return ok(service.clearSection(sectionId)); }

    public record CopyBody(List<UUID> targets, boolean replace) {}

    @PostMapping("/sections/{sectionId}/copy")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> copy(@PathVariable UUID sectionId, @RequestBody CopyBody body) {
        return ok(service.copy(sectionId, body.targets(), body.replace()));
    }

    @GetMapping("/substitutions")
    @PreAuthorize(STAFF)
    public ResponseEntity<ApiResponse<?>> substitutions(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(service.substitutionDay(date));
    }

    @GetMapping("/substitutions/free")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> free(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, @RequestParam UUID slotId) {
        return ok(service.freeTeachers(date, slotId));
    }

    public record SubBody(UUID lessonId, LocalDate date, UUID substituteId, String reason) {}

    @PostMapping("/substitutions")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> addSub(@RequestBody SubBody b) {
        return ok(service.addSubstitution(b.lessonId(), b.date(), b.substituteId(), b.reason()));
    }

    @DeleteMapping("/substitutions/{id}")
    @PreAuthorize(MANAGE)
    public ResponseEntity<ApiResponse<?>> removeSub(@PathVariable UUID id) { return ok(service.removeSubstitution(id)); }
}
