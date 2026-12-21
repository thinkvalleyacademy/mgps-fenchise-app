package com.mgps.dailylife;

import com.mgps.common.dto.ApiResponse;
import com.mgps.communication.controller.AnnouncementController;
import com.mgps.dailylife.DailyDtos.*;
import com.mgps.storage.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/** Play-school daily life. Who may read or write is decided per class and per child in {@link DailyLifeService}. */
@RestController
@PreAuthorize("isAuthenticated()")
public class DailyLifeController {

    private final DailyLifeService service;
    private final FileStorageService files;

    public DailyLifeController(DailyLifeService service, FileStorageService files) {
        this.service = service;
        this.files = files;
    }

    // ---- diary
    @GetMapping("/daily/diary")
    public ResponseEntity<ApiResponse<?>> sheet(@RequestParam UUID classId,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(service.sheet(classId, date), "Diary");
    }

    @PutMapping("/daily/diary")
    public ResponseEntity<ApiResponse<?>> save(@RequestBody DiarySave req) {
        return ok(service.save(req), "Diary saved");
    }

    @PostMapping("/daily/diary/{studentId}/{date}/photo")
    public ResponseEntity<ApiResponse<?>> setPhoto(@PathVariable UUID studentId, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                                   @RequestBody PhotoUpload upload) {
        return ok(service.setPhoto(studentId, date, upload), "Photo added");
    }

    @DeleteMapping("/daily/diary/{studentId}/{date}/photo")
    public ResponseEntity<ApiResponse<?>> removePhoto(@PathVariable UUID studentId, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        service.removePhoto(studentId, date);
        return ok(Map.of(), "Photo removed");
    }

    @GetMapping("/daily/diary/{studentId}/{date}/photo")
    public ResponseEntity<Resource> photo(@PathVariable UUID studentId, @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return AnnouncementController.fileResponse(files, service.diaryPhoto(studentId, date), "photo-" + date);
    }

    // ---- parent
    @GetMapping("/daily/children/{studentId}/day")
    public ResponseEntity<ApiResponse<?>> day(@PathVariable UUID studentId,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(service.day(studentId, date), "Day");
    }

    @GetMapping("/daily/children/{studentId}/homework")
    public ResponseEntity<ApiResponse<?>> childHomework(@PathVariable UUID studentId) {
        return ok(service.childHomework(studentId), "Homework");
    }

    @PostMapping("/daily/children/{studentId}/homework/{homeworkId}/done")
    public ResponseEntity<ApiResponse<?>> markDone(@PathVariable UUID studentId, @PathVariable UUID homeworkId,
                                                   @RequestParam(defaultValue = "true") boolean done) {
        return ok(service.markDone(studentId, homeworkId, done), done ? "Marked done" : "Marked not done");
    }

    // ---- class updates
    @GetMapping("/daily/updates")
    public ResponseEntity<ApiResponse<?>> updates(@RequestParam UUID classId,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ok(service.listUpdates(classId, from, to), "Updates");
    }

    @PostMapping("/daily/updates")
    public ResponseEntity<ApiResponse<?>> postUpdate(@RequestBody UpdateInput in) {
        return ok(service.postUpdate(in), "Update posted");
    }

    @DeleteMapping("/daily/updates/{id}")
    public ResponseEntity<ApiResponse<?>> deleteUpdate(@PathVariable UUID id) {
        service.deleteUpdate(id);
        return ok(Map.of(), "Update deleted");
    }

    @GetMapping("/daily/updates/{id}/photos/{photoId}")
    public ResponseEntity<Resource> updatePhoto(@PathVariable UUID id, @PathVariable UUID photoId) {
        return AnnouncementController.fileResponse(files, service.updatePhoto(id, photoId), "photo");
    }

    // ---- homework
    @GetMapping("/daily/homework")
    public ResponseEntity<ApiResponse<?>> homework(@RequestParam UUID classId) {
        return ok(service.listHomework(classId), "Homework");
    }

    @PostMapping("/daily/homework")
    public ResponseEntity<ApiResponse<?>> createHomework(@RequestBody HomeworkInput in) {
        return ok(service.createHomework(in), "Homework set");
    }

    @PutMapping("/daily/homework/{id}")
    public ResponseEntity<ApiResponse<?>> updateHomework(@PathVariable UUID id, @RequestBody HomeworkInput in) {
        return ok(service.updateHomework(id, in), "Homework updated");
    }

    @DeleteMapping("/daily/homework/{id}")
    public ResponseEntity<ApiResponse<?>> deleteHomework(@PathVariable UUID id) {
        service.deleteHomework(id);
        return ok(Map.of(), "Homework deleted");
    }

    @GetMapping("/daily/homework/{id}/attachment")
    public ResponseEntity<Resource> homeworkFile(@PathVariable UUID id) {
        Homework h = service.homeworkFile(id);
        return AnnouncementController.fileResponse(files, h.getAttachmentRef(), h.getAttachmentName());
    }

    // ---- pickup
    @GetMapping("/daily/pickup/search")
    public ResponseEntity<ApiResponse<?>> search(@RequestParam UUID schoolId, @RequestParam String q) {
        return ok(service.searchChildren(schoolId, q), "Children");
    }

    @GetMapping("/daily/pickup/today")
    public ResponseEntity<ApiResponse<?>> gate(@RequestParam UUID schoolId, @RequestParam(required = false) UUID classId,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ok(service.gate(schoolId, classId, date), "Gate");
    }

    @GetMapping("/daily/pickup/{studentId}")
    public ResponseEntity<ApiResponse<?>> card(@PathVariable UUID studentId) {
        return ok(service.card(studentId), "Pickup card");
    }

    @PostMapping("/daily/pickup")
    public ResponseEntity<ApiResponse<?>> record(@RequestBody PickupInput in) {
        return ok(service.recordPickup(in), "Pickup recorded");
    }

    // ---- school options
    @GetMapping("/school-options")
    public ResponseEntity<ApiResponse<?>> options(@RequestParam UUID schoolId) {
        return ok(service.options(schoolId), "Options");
    }

    @PutMapping("/school-options")
    public ResponseEntity<ApiResponse<?>> saveOptions(@RequestParam UUID schoolId, @RequestBody Options in) {
        return ok(service.saveOptions(schoolId, in), "Options saved");
    }

    private static ResponseEntity<ApiResponse<?>> ok(Object data, String message) {
        return ResponseEntity.ok(ApiResponse.success(data, message));
    }
}
