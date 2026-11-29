package com.mgps.audit;

import com.mgps.common.dto.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Platform audit trail for the Super Admin console. Reads the master database's
 * activity log; emails are already masked when written.
 */
@RestController
@RequestMapping("/audit")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AuditLogController {

    private final ActivityLogService activityLogService;

    public AuditLogController(ActivityLogService activityLogService) {
        this.activityLogService = activityLogService;
    }

    @GetMapping("/logs")
    public ResponseEntity<ApiResponse<?>> logs(@RequestParam(required = false) UUID schoolId,
                                               @RequestParam(required = false) String action,
                                               @RequestParam(defaultValue = "100") int limit) {
        return ResponseEntity.ok(ApiResponse.success(activityLogService.search(schoolId, action, limit), "Audit logs retrieved successfully"));
    }
}
