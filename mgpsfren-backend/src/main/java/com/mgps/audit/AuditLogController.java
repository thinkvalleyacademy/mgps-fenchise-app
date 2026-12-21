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
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_REGIONAL')")
public class AuditLogController {

    private final ActivityLogService activityLogService;

    private final com.mgps.headoffice.HeadOfficeAccess headOffice;

    public AuditLogController(ActivityLogService activityLogService, com.mgps.headoffice.HeadOfficeAccess headOffice) {
        this.activityLogService = activityLogService;
        this.headOffice = headOffice;
    }

    @GetMapping("/logs")
    public ResponseEntity<ApiResponse<?>> logs(@RequestParam(required = false) UUID schoolId,
                                               @RequestParam(required = false) String action,
                                               @RequestParam(defaultValue = "100") int limit) {
        var visible = headOffice.visibleSchools();
        if (visible.isPresent()) {
            if (schoolId != null && !visible.get().contains(schoolId)) {
                throw new org.springframework.security.access.AccessDeniedException("This branch is not assigned to you");
            }
            var schools = schoolId != null ? java.util.Set.of(schoolId) : visible.get();
            return ResponseEntity.ok(ApiResponse.success(activityLogService.search(schools, action, limit), "Audit logs retrieved successfully"));
        }
        return ResponseEntity.ok(ApiResponse.success(activityLogService.search(schoolId, action, limit), "Audit logs retrieved successfully"));
    }
}
