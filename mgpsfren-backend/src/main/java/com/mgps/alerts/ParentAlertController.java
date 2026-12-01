package com.mgps.alerts;

import com.mgps.common.dto.ApiResponse;
import com.mgps.tenant.TenantGuard;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Lets a school admin send today's parent notices now instead of waiting for the daily run. */
@RestController
@RequestMapping("/alerts")
@PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL')")
public class ParentAlertController {

    private final ParentAlertService alertService;
    private final TenantGuard tenantGuard;
    private final ZoneId zone;

    public ParentAlertController(ParentAlertService alertService, TenantGuard tenantGuard,
                                 @Value("${alerts.zone:Asia/Kolkata}") String zone) {
        this.alertService = alertService;
        this.tenantGuard = tenantGuard;
        this.zone = ZoneId.of(zone);
    }

    @PostMapping("/run")
    public ResponseEntity<ApiResponse<?>> runNow(@RequestParam UUID schoolId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDate today = LocalDate.now(zone);
        return ResponseEntity.ok(ApiResponse.success(alertService.runForSchool(schoolId, today), "Parent notices sent"));
    }
}
