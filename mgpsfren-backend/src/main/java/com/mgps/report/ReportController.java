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
    private final com.mgps.headoffice.HeadOfficeAccess headOffice;

    public ReportController(ReportService reportService, com.mgps.headoffice.HeadOfficeAccess headOffice) {
        this.reportService = reportService;
        this.headOffice = headOffice;
    }

    /** Fee collection and dues (with fines) for one academic year; the active year by default. */
    @GetMapping("/fees")
    @PreAuthorize("hasAuthority('FEE_MANAGE') or hasAnyRole('HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> fees(@RequestParam UUID schoolId,
                                               @RequestParam(required = false) UUID academicYearId,
                                               @RequestParam(required = false) UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(reportService.feeReport(schoolId, academicYearId, classId), "Fee report generated"));
    }

    /** Fees received in a date range (this month by default): by day, mode and class, and every receipt. */
    @GetMapping("/collections")
    @PreAuthorize("hasAuthority('FEE_MANAGE') or hasAnyRole('HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> collections(@RequestParam UUID schoolId,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                      @RequestParam(required = false) UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(reportService.collectionsReport(schoolId, from, to, classId), "Collections report generated"));
    }

    /** Class-wise attendance over a range (this month by default) and students below the threshold. */
    @GetMapping("/attendance")
    @PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN', 'HO_READONLY', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> attendance(@RequestParam UUID schoolId,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                     @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                     @RequestParam(required = false) Integer threshold,
                                                     @RequestParam(required = false) UUID classId) {
        return ResponseEntity.ok(ApiResponse.success(reportService.attendanceReport(schoolId, from, to, threshold, classId), "Attendance report generated"));
    }

    /** One row per school: students, fee collection and dues, and attendance and fees received over a range (last 30 days by default). */
    @GetMapping("/franchise")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'HO_READONLY', 'HO_FINANCE', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> franchise(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        ReportDtos.FranchiseReport report = reportService.franchiseReport(from, to);
        var visible = headOffice.visibleSchools();
        if (visible.isPresent()) {
            // A regional manager sees only their own branches, and totals for those alone.
            var rows = report.rows().stream().filter(r -> visible.get().contains(r.schoolId())).toList();
            report = new ReportDtos.FranchiseReport(report.generatedAt(), rows.size(),
                rows.stream().mapToInt(ReportDtos.FranchiseSchoolRow::activeStudents).sum(),
                rows.stream().map(ReportDtos.FranchiseSchoolRow::feeCollected).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add),
                rows.stream().map(ReportDtos.FranchiseSchoolRow::feeOutstanding).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add),
                rows, report.from(), report.to(),
                rows.stream().map(ReportDtos.FranchiseSchoolRow::collectedInRange).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
        }
        return ResponseEntity.ok(ApiResponse.success(report, "Franchise report generated"));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private PeopleReportService peopleReportService;

    /** Admissions, enquiries, class strength and staff over a range (the last six months by default). */
    @GetMapping("/people")
    @PreAuthorize("hasAnyRole('SCHOOL_ADMIN', 'PRINCIPAL', 'SUPER_ADMIN', 'HO_READONLY', 'HO_REGIONAL')")
    public ResponseEntity<ApiResponse<?>> people(@RequestParam UUID schoolId,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(peopleReportService.report(schoolId, from, to), "People report generated"));
    }
}
