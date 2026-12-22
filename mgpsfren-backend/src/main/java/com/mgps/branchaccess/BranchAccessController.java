package com.mgps.branchaccess;

import com.mgps.common.dto.ApiResponse;
import com.mgps.report.ReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Owners who run several branches (#63): their branches, switching between them, and one report across them. */
@RestController
public class BranchAccessController {
    private final BranchAccessService access;
    private final ReportService reports;

    public BranchAccessController(BranchAccessService access, ReportService reports) {
        this.access = access;
        this.reports = reports;
    }

    @GetMapping("/me/branches")
    public ResponseEntity<ApiResponse<?>> myBranches() {
        return ResponseEntity.ok(ApiResponse.success(access.myBranches(), "OK"));
    }

    public record SwitchTo(UUID schoolId) {}

    @PostMapping("/me/branch")
    @PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL')")
    public ResponseEntity<ApiResponse<?>> switchTo(@RequestBody SwitchTo body) {
        return ResponseEntity.ok(ApiResponse.success(access.switchTo(body.schoolId()), "Switched branch"));
    }

    /** The franchise report for just the branches the caller runs. */
    @GetMapping("/reports/my-branches")
    @PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL')")
    public ResponseEntity<ApiResponse<?>> report(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        java.util.Set<UUID> mine = access.myBranchIds();
        return ResponseEntity.ok(ApiResponse.success(
            com.mgps.tenant.TenantGuard.alsoAllowing(mine, () -> reports.franchiseReport(from, to, mine)), "OK"));
    }

    @GetMapping("/head-office/branch-admins/{userId}/branches")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> grants(@PathVariable UUID userId) {
        return ResponseEntity.ok(ApiResponse.success(access.grantsOf(userId), "OK"));
    }

    public record Grants(List<UUID> schoolIds) {}

    @PutMapping("/head-office/branch-admins/{userId}/branches")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> setGrants(@PathVariable UUID userId, @RequestBody Grants body) {
        return ResponseEntity.ok(ApiResponse.success(access.setGrants(userId, body.schoolIds()), "Branches saved"));
    }
}
