package com.mgps.report;

import com.mgps.common.dto.ApiResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    /** Fee collection and dues (with fines) for one academic year; the active year by default. */
    @GetMapping("/fees")
    @PreAuthorize("hasAuthority('FEE_MANAGE')")
    public ResponseEntity<ApiResponse<?>> fees(@RequestParam UUID schoolId,
                                               @RequestParam(required = false) UUID academicYearId) {
        return ResponseEntity.ok(ApiResponse.success(reportService.feeReport(schoolId, academicYearId), "Fee report generated"));
    }

    /** Class-wise attendance over a range (this month by default) and students below the threshold. */
    @GetMapping("/attendance")
    @PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> attendance(@RequestParam UUID schoolId,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                     @RequestParam(required = false) Integer threshold) {
        return ResponseEntity.ok(ApiResponse.success(reportService.attendanceReport(schoolId, from, to, threshold), "Attendance report generated"));
    }

    /** One row per school: students, fee collection and dues, 30-day attendance. */
    @GetMapping("/franchise")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<?>> franchise() {
        return ResponseEntity.ok(ApiResponse.success(reportService.franchiseReport(), "Franchise report generated"));
    }
}
