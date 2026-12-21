package com.mgps.communication.query;

import com.mgps.common.dto.ApiResponse;
import com.mgps.communication.controller.AnnouncementController;
import com.mgps.communication.query.QueryDtos.*;
import com.mgps.storage.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Parent questions. Who may see or act on each is decided per question in {@link QueryService}. */
@RestController
@RequestMapping("/queries")
@PreAuthorize("isAuthenticated()")
public class QueryController {

    private final QueryService service;
    private final FileStorageService files;

    public QueryController(QueryService service, FileStorageService files) {
        this.service = service;
        this.files = files;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<?>> ask(@RequestBody NewQuery req) {
        return ResponseEntity.ok(ApiResponse.success(service.ask(req), "Question sent to the school"));
    }

    /** filter: open (default), mine, unassigned, resolved, all. Parents get their own. */
    @GetMapping
    public ResponseEntity<ApiResponse<?>> list(@RequestParam(required = false) UUID schoolId, @RequestParam(required = false) String filter) {
        return ResponseEntity.ok(ApiResponse.success(service.list(schoolId, filter), "Questions"));
    }

    @GetMapping("/count")
    public ResponseEntity<ApiResponse<?>> count(@RequestParam(required = false) UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.counts(schoolId), "Counts"));
    }

    @GetMapping("/assignees")
    public ResponseEntity<ApiResponse<?>> assignees(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(service.assignees(schoolId), "Staff"));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<?>> open(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.open(id), "Question"));
    }

    @PostMapping("/{id}/messages")
    public ResponseEntity<ApiResponse<?>> reply(@PathVariable UUID id, @RequestBody Reply reply) {
        return ResponseEntity.ok(ApiResponse.success(service.reply(id, reply), "Reply sent"));
    }

    @PostMapping("/{id}/assign")
    public ResponseEntity<ApiResponse<?>> assign(@PathVariable UUID id, @RequestBody Assign assign) {
        return ResponseEntity.ok(ApiResponse.success(service.assign(id, assign), "Assigned"));
    }

    @PostMapping("/{id}/resolve")
    public ResponseEntity<ApiResponse<?>> resolve(@PathVariable UUID id, @RequestBody(required = false) Resolve resolve) {
        return ResponseEntity.ok(ApiResponse.success(service.resolve(id, resolve), "Marked resolved"));
    }

    @GetMapping("/{id}/messages/{messageId}/attachment")
    public ResponseEntity<Resource> attachment(@PathVariable UUID id, @PathVariable UUID messageId) {
        QueryMessage m = service.attachment(id, messageId);
        return AnnouncementController.fileResponse(files, m.getAttachmentRef(), m.getAttachmentName());
    }
}
