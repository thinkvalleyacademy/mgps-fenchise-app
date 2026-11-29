package com.mgps.portal;

import com.mgps.common.dto.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/** Parent-facing, read-only endpoints for the caller's own linked children. */
@RestController
@RequestMapping("/portal/children")
@PreAuthorize("hasAnyRole('PARENT', 'STUDENT')")
public class ParentPortalController {

    private final ParentPortalService portalService;

    public ParentPortalController(ParentPortalService portalService) {
        this.portalService = portalService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<?>> children() {
        return ResponseEntity.ok(ApiResponse.success(portalService.myChildren(), "Children retrieved successfully"));
    }

    @GetMapping("/{studentId}/attendance")
    public ResponseEntity<ApiResponse<?>> attendance(@PathVariable UUID studentId,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(portalService.attendance(studentId, from, to), "Attendance retrieved successfully"));
    }

    @GetMapping("/{studentId}/fees")
    public ResponseEntity<ApiResponse<?>> fees(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(portalService.fees(studentId), "Fees retrieved successfully"));
    }

    @GetMapping("/{studentId}/progress")
    public ResponseEntity<ApiResponse<?>> progress(@PathVariable UUID studentId) {
        return ResponseEntity.ok(ApiResponse.success(portalService.progress(studentId), "Progress reports retrieved successfully"));
    }
}
