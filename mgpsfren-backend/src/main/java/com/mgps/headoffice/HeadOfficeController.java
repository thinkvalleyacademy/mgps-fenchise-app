package com.mgps.headoffice;

import com.mgps.common.dto.ApiResponse;
import com.mgps.audit.ActivityLogService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Branch assignments for regional managers. Only the super admin changes them. */
@RestController
@RequestMapping("/head-office")
public class HeadOfficeController {

    public record BranchesRequest(List<UUID> schoolIds) {}

    private final HeadOfficeAccess access;
    private final ActivityLogService activityLog;

    public HeadOfficeController(HeadOfficeAccess access, ActivityLogService activityLog) {
        this.access = access;
        this.activityLog = activityLog;
    }

    @GetMapping("/users/{userId}/branches")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Set<UUID>>> branches(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(access.scopeOf(userId), "Branches retrieved"));
    }

    @PutMapping("/users/{userId}/branches")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Set<UUID>>> setBranches(@PathVariable UUID userId, @RequestBody BranchesRequest request) {
        Set<UUID> saved = access.setScope(userId, request.schoolIds());
        activityLog.recordByCurrentUser(null, "HEAD_OFFICE_BRANCHES_SET", "USER", userId,
            Map.of("schoolIds", saved.toString()));
        return ResponseEntity.ok(ApiResponse.success(saved, "Branches saved"));
    }

    /** The caller's own branches; empty with allBranches=true for everyone but regional managers. */
    @GetMapping("/me/branches")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> myBranches() {
        var visible = access.visibleSchools();
        return ResponseEntity.ok(ApiResponse.success(
            Map.of("allBranches", visible.isEmpty(), "schoolIds", visible.orElse(Set.of())), "Branches retrieved"));
    }
}
