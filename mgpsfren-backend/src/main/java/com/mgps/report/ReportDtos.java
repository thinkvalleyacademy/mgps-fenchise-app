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

    public record FeeReport(UUID academicYearId, String academicYearName, UUID classId, BigDecimal expected, BigDecimal collected,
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
                                           double attendancePercent,
                                           /** Most marked days in a row absent in the range, and the run still going at its end. */
                                           int longestAbsentStreak, int currentAbsentStreak) {
    }

    /** One school day that has at least one mark: the trend behind the overall percent. */
    public record DayAttendance(LocalDate date, int present, int absent, int leave, double attendancePercent) {
    }

    public record AttendanceReport(LocalDate from, LocalDate to, UUID classId, int threshold, double overallPercent,
                                   List<ClassAttendanceSummary> classes,
                                   List<StudentAttendanceSummary> lowAttendance,
                                   List<DayAttendance> days,
                                   /** True when the caller may not see individual children: {@code lowAttendance} is then empty. */
                                   boolean individualsHidden,
                                   /** Children below the threshold, also counted when the list itself is hidden. */
                                   int lowAttendanceCount,
                                   /** Children absent STREAK_DAYS+ marked days in a row: chronic absence to follow up. */
                                   List<StudentAttendanceSummary> absentStreaks,
                                   int absentStreakCount) {
        public static final int STREAK_DAYS = 3;
    }

    // --- Franchise ---

    public record FranchiseSchoolRow(UUID schoolId, String schoolName, String city, String status, String planName,
                                     int activeStudents, BigDecimal feeCollected, BigDecimal feeOutstanding,
                                     Double attendancePercent30d, String error,
                                     /** Fees received between the report's from and to dates. */
                                     BigDecimal collectedInRange) {
    }

    public record FranchiseReport(LocalDateTime generatedAt, int schools, int activeStudents,
                                  BigDecimal feeCollected, BigDecimal feeOutstanding,
                                  List<FranchiseSchoolRow> rows,
                                  /** Range for attendance and fees received (attendance was a fixed 30 days before). */
                                  LocalDate from, LocalDate to, BigDecimal collectedInRange) {
    }

    // --- Collections (fees received in a date range) ---
    public record PaymentRow(String receiptNumber, LocalDateTime paidAt, String mode, BigDecimal amount, String transactionId,
                             UUID studentId, String studentName, String admissionNumber, UUID classId, String className,
                             String feeName) {
    }

    public record CollectionDay(LocalDate date, BigDecimal amount, int payments) {
    }

    public record ModeTotal(String mode, BigDecimal amount, int payments) {
    }

    public record ClassCollection(UUID classId, String className, BigDecimal amount, int payments, int children) {
    }

    public record CollectionsReport(LocalDate from, LocalDate to, UUID classId, BigDecimal total, int payments, int children,
                                    List<CollectionDay> days, List<ModeTotal> modes, List<ClassCollection> classes,
                                    List<PaymentRow> rows, boolean individualsHidden) {
    }
}
