package com.mgps.audit;

import com.mgps.audit.ActivityLogService.ActivityLogRecord;
import com.mgps.common.dto.ApiResponse;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.service.DatabaseProvisioningService;
import com.mgps.tenant.TenantExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Audit trail for head office. Platform actions are logged in the master database and a
 * branch's own actions (admissions, deletes, notices…) in that branch's database, so this
 * reads both and merges them. Emails are already masked when written.
 */
@RestController
@RequestMapping("/audit")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_REGIONAL')")
public class AuditLogController {

    private static final Logger log = LoggerFactory.getLogger(AuditLogController.class);

    private final ActivityLogService activityLogService;
    private final HeadOfficeAccess headOffice;
    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    private final DatabaseProvisioningService databases;

    public AuditLogController(ActivityLogService activityLogService, HeadOfficeAccess headOffice, SchoolRepository schools,
                              TenantExecutionService tenants, DatabaseProvisioningService databases) {
        this.activityLogService = activityLogService;
        this.headOffice = headOffice;
        this.schools = schools;
        this.tenants = tenants;
        this.databases = databases;
    }

    @GetMapping("/logs")
    public ResponseEntity<ApiResponse<?>> logs(@RequestParam(required = false) UUID schoolId,
                                               @RequestParam(required = false) String action,
                                               @RequestParam(defaultValue = "100") int limit,
                                               @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
                                               @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
                                               @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime before) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        java.time.LocalDateTime start = from != null ? from.atStartOfDay() : null;
        java.time.LocalDateTime end = to != null ? to.plusDays(1).atStartOfDay() : null;
        Optional<Set<UUID>> visible = headOffice.visibleSchools();
        if (visible.isPresent() && schoolId != null && !visible.get().contains(schoolId)) {
            throw new AccessDeniedException("This branch is not assigned to you");
        }

        List<School> branches = tenants.inMaster(() -> schools.findAll()).stream()
            .filter(s -> schoolId == null || s.getId().equals(schoolId))
            .filter(s -> visible.map(v -> v.contains(s.getId())).orElse(true))
            .toList();

        List<ActivityLogRecord> all = new ArrayList<>();
        if (visible.isEmpty()) {
            all.addAll(tenants.inMaster(() -> activityLogService.search(schoolId, action, start, end, before, safeLimit)));
        } else {
            for (School s : branches) {
                all.addAll(tenants.inMaster(() -> activityLogService.search(s.getId(), action, start, end, before, safeLimit)));
            }
        }
        for (School s : branches) {
            all.addAll(branchLog(s, action, start, end, before, safeLimit));
        }

        // Some actions are written to both databases: keep one of each.
        Map<String, ActivityLogRecord> unique = new LinkedHashMap<>();
        all.stream().sorted(Comparator.comparing(ActivityLogRecord::createdAt).reversed()).forEach(r -> unique.putIfAbsent(
            r.action() + "|" + r.entityId() + "|" + r.createdAt().truncatedTo(ChronoUnit.SECONDS), r));
        List<ActivityLogRecord> result = unique.values().stream().limit(safeLimit).toList();
        return ResponseEntity.ok(ApiResponse.success(result, "Audit logs retrieved successfully"));
    }

    /** A branch's own log; rows written before the school id was recorded get it filled in. */
    private List<ActivityLogRecord> branchLog(School s, String action, java.time.LocalDateTime start, java.time.LocalDateTime end,
                                             java.time.LocalDateTime before, int limit) {
        try {
            if (s.getDatabaseName() == null || !Boolean.TRUE.equals(tenants.inMaster(() -> databases.databaseExists(s.getDatabaseName())))) {
                return List.of();
            }
            return tenants.inTenant(s, () -> activityLogService.search(null, action, start, end, before, limit)).stream()
                .map(r -> r.schoolId() != null ? r : new ActivityLogRecord(r.id(), s.getId(), r.actorUserId(), r.actorEmail(),
                    r.action(), r.entityType(), r.entityId(), r.details(), r.createdAt()))
                .filter(r -> s.getId().equals(r.schoolId()))
                .toList();
        } catch (RuntimeException ex) {
            log.warn("Audit log: could not read branch {} ({})", s.getId(), ex.getMessage());
            return List.of();
        }
    }
}
