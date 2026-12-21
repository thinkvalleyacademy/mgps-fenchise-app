package com.mgps.student.contacts;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
public class ContactChangeController {

    private final ContactChangeService service;

    public ContactChangeController(ContactChangeService service) {
        this.service = service;
    }

    @GetMapping("/portal/contacts")
    @PreAuthorize("hasAnyRole('PARENT', 'STUDENT')")
    public ResponseEntity<ApiResponse<?>> mine() {
        return ResponseEntity.ok(ApiResponse.success(service.myChildren(), "Contacts retrieved"));
    }

    @PostMapping("/portal/children/{studentId}/contact-change")
    @PreAuthorize("hasRole('PARENT')")
    public ResponseEntity<ApiResponse<?>> request(@PathVariable UUID studentId, @RequestBody ContactDtos.ChangeRequestBody body) {
        return ResponseEntity.ok(ApiResponse.success(service.request(studentId, body),
            "Sent to the school. The change applies once they approve it."));
    }

    @GetMapping("/contact-changes")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> list(@RequestParam UUID schoolId, @RequestParam(defaultValue = "true") boolean pending) {
        return ResponseEntity.ok(ApiResponse.success(service.list(schoolId, pending), "Requests retrieved"));
    }

    @GetMapping("/contact-changes/count")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> count(@RequestParam UUID schoolId) {
        return ResponseEntity.ok(ApiResponse.success(Map.of("pending", service.pendingCount(schoolId)), "Count retrieved"));
    }

    @PostMapping("/contact-changes/{id}/approve")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> approve(@PathVariable UUID id, @RequestBody(required = false) ContactDtos.Decision d) {
        return ResponseEntity.ok(ApiResponse.success(service.approve(id, d == null ? null : d.note()), "Approved and applied"));
    }

    @PostMapping("/contact-changes/{id}/reject")
    @PreAuthorize("hasAuthority('STUDENT_MANAGE')")
    public ResponseEntity<ApiResponse<?>> reject(@PathVariable UUID id, @RequestBody(required = false) ContactDtos.Decision d) {
        return ResponseEntity.ok(ApiResponse.success(service.reject(id, d == null ? null : d.note()), "Request declined"));
    }
}
