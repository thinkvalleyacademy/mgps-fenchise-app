package com.mgps.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class ReportDtos {
    private ReportDtos() {
    }

    // --- Fees ---

    public record FeeDueRow(UUID studentId, String studentName, String admissionNumber, UUID classId, String className,
                            String parentName, String parentPhone, BigDecimal totalDue, BigDecimal paid,
                            BigDecimal discount, BigDecimal fine, BigDecimal outstanding, LocalDate oldestDueDate) {
    }

    public record ClassFeeRow(UUID classId, String className, int students, BigDecimal expected, BigDecimal collected,
                              BigDecimal discounted, BigDecimal fines, BigDecimal outstanding) {
    }

    public record FeeReport(UUID academicYearId, String academicYearName, BigDecimal expected, BigDecimal collected,
                            BigDecimal discounted, BigDecimal fines, BigDecimal outstanding, int studentsWithDues,
                            List<ClassFeeRow> classes, List<FeeDueRow> dues,
                            /** True when the caller may not see individual children: {@code dues} is then empty. */
                            boolean individualsHidden) {
    }

    // --- Attendance ---

    public record ClassAttendanceSummary(UUID classId, String className, int students, int daysMarked,
                                         int present, int absent, int leave, double attendancePercent) {
    }

    public record StudentAttendanceSummary(UUID studentId, String studentName, String admissionNumber,
                                           String className, String parentPhone, int present, int absent, int leave,
                                           double attendancePercent) {
    }

    /** One school day that has at least one mark: the trend behind the overall percent. */
    public record DayAttendance(LocalDate date, int present, int absent, int leave, double attendancePercent) {
    }

    public record AttendanceReport(LocalDate from, LocalDate to, int threshold, double overallPercent,
                                   List<ClassAttendanceSummary> classes,
                                   List<StudentAttendanceSummary> lowAttendance,
                                   List<DayAttendance> days,
                                   /** True when the caller may not see individual children: {@code lowAttendance} is then empty. */
                                   boolean individualsHidden,
                                   /** Children below the threshold, also counted when the list itself is hidden. */
                                   int lowAttendanceCount) {
    }

    // --- Franchise ---

    public record FranchiseSchoolRow(UUID schoolId, String schoolName, String city, String status, String planName,
                                     int activeStudents, BigDecimal feeCollected, BigDecimal feeOutstanding,
                                     Double attendancePercent30d, String error) {
    }

    public record FranchiseReport(LocalDateTime generatedAt, int schools, int activeStudents,
                                  BigDecimal feeCollected, BigDecimal feeOutstanding,
                                  List<FranchiseSchoolRow> rows) {
    }
}
