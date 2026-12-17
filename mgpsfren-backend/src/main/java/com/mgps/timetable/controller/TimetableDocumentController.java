package com.mgps.timetable.controller;

import com.mgps.common.dto.ApiResponse;
import com.mgps.timetable.service.TimetableDocumentService;
import com.mgps.timetable.service.TimetableDocumentService.TimetableDocumentView;
import com.mgps.timetable.service.TimetableDocumentService.UploadRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Uploaded timetables: admins upload, everyone with TIMETABLE_VIEW sees what applies to them. */
@RestController
@RequestMapping("/timetable/documents")
public class TimetableDocumentController {

    private final TimetableDocumentService service;

    public TimetableDocumentController(TimetableDocumentService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('TIMETABLE_VIEW')")
    public ResponseEntity<ApiResponse<List<TimetableDocumentView>>> list(@RequestParam UUID schoolId,
                                                                         @RequestParam(required = false) UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(service.list(schoolId, classId), "Timetables retrieved"));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('TIMETABLE_MANAGE')")
    public ResponseEntity<ApiResponse<TimetableDocumentView>> upload(@RequestBody UploadRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success(service.upload(request), "Timetable uploaded"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('TIMETABLE_MANAGE')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable UUID id) {
        service.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Timetable deleted"));
    }
}
