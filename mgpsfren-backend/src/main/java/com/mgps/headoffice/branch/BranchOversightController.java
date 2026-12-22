package com.mgps.headoffice.branch;

import com.mgps.common.dto.ApiResponse;
import com.mgps.headoffice.HeadOfficeAccess;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Head office looking into a branch (#40): a read-only operations view, and audited support views. */
@RestController
@RequestMapping("/head-office")
public class BranchOversightController {
    private static final String HEAD_OFFICE = "hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')";
    private final BranchOperationsService operations;
    private final SupportSessionService support;
    private final HeadOfficeAccess access;

    public BranchOversightController(BranchOperationsService operations, SupportSessionService support, HeadOfficeAccess access) {
        this.operations = operations;
        this.support = support;
        this.access = access;
    }

    private void visible(UUID schoolId) {
        if (!access.canSee(schoolId)) throw new AccessDeniedException("This branch isn't in your region");
    }

    @GetMapping("/branches/{schoolId}/operations")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> operations(@PathVariable UUID schoolId) {
        visible(schoolId);
        return ResponseEntity.ok(ApiResponse.success(operations.operations(schoolId), "OK"));
    }

    @GetMapping("/branches/{schoolId}/support-sessions")
    @PreAuthorize(HEAD_OFFICE)
    public ResponseEntity<ApiResponse<?>> history(@PathVariable UUID schoolId) {
        visible(schoolId);
        return ResponseEntity.ok(ApiResponse.success(support.history(schoolId), "OK"));
    }

    public record StartSupport(String reason, Integer minutes) {}

    @PostMapping("/branches/{schoolId}/support-sessions")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> start(@PathVariable UUID schoolId, @RequestBody StartSupport body, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success(support.start(schoolId, body.reason(), body.minutes(), request), "Support view opened"));
    }

    @PostMapping("/support-sessions/{id}/end")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> end(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(support.end(id), "Support view ended"));
    }
}
