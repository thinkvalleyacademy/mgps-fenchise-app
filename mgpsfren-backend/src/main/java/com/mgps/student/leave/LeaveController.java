package com.mgps.student.leave;

import com.mgps.common.dto.ApiResponse;
import com.mgps.communication.controller.AnnouncementController;
import com.mgps.storage.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/leave")
public class LeaveController {

    private final LeaveService service;
    private final FileStorageService files;

    public LeaveController(LeaveService service, FileStorageService files) {
        this.service = service;
        this.files = files;
    }

    // parent
    @GetMapping("/children/{studentId}")
    public ResponseEntity<ApiResponse<?>> mine(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(service.parentView(studentId), "Leave and absences"));
    }

    @PostMapping("/children/{studentId}")
    public ResponseEntity<ApiResponse<?>> apply(@PathVariable UUID studentId, @RequestBody LeaveService.Apply body) {
        return ResponseEntity.ok(ApiResponse.success(service.apply(studentId, body), "Leave asked for"));
    }

    @PostMapping("/children/{studentId}/explain")
    public ResponseEntity<ApiResponse<?>> explain(@PathVariable UUID studentId, @RequestBody LeaveService.Explain body) {
        return ResponseEntity.ok(ApiResponse.success(service.explain(studentId, body), "Reason sent"));
    }

    @PostMapping("/requests/{id}/cancel")
    public ResponseEntity<ApiResponse<?>> cancel(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.cancel(id), "Leave cancelled"));
    }

    @GetMapping("/requests/{id}/attachment")
    public ResponseEntity<Resource> attachment(@PathVariable UUID id) {
        LeaveRequest r = service.attachmentOf(id);
        return AnnouncementController.fileResponse(files, r.getAttachmentRef(), r.getAttachmentName());
    }

    // staff
    @GetMapping("/requests")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> list(@RequestParam UUID schoolId, @RequestParam(defaultValue = "pending") String status) {
        return ResponseEntity.ok(ApiResponse.success(service.staffList(schoolId, status), "Leave requests"));
    }

    @GetMapping("/requests/count")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> count(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(Map.of("pending", service.pendingCount(schoolId)), "Pending"));
    }

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> approve(@PathVariable UUID id, @RequestBody(required = false) LeaveService.Decision body) {
        return ResponseEntity.ok(ApiResponse.success(service.approve(id, body), "Leave approved"));
    }

    @PostMapping("/requests/{id}/decline")
    @PreAuthorize("hasAnyAuthority('ATTENDANCE_VIEW','ATTENDANCE_MARK')")
    public ResponseEntity<ApiResponse<?>> decline(@PathVariable UUID id, @RequestBody(required = false) LeaveService.Decision body) {
        return ResponseEntity.ok(ApiResponse.success(service.decline(id, body), "Leave not approved"));
    }
}
