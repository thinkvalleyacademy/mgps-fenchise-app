package com.mgps.report;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.fee.dto.StudentFeeDTO;
import com.mgps.fee.service.FeeService;
import com.mgps.report.ReportDtos.*;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.school.service.DatabaseProvisioningService;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantContext;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Read-only reports for school staff (fees, attendance) and the franchise owner
 * (one row per school). Deliberately not @Transactional at class level: the
 * franchise report switches between tenant databases with
 * {@link TenantExecutionService#inTenant}, which opens its own transaction per
 * school, and an outer transaction would pin every query to the master connection.
 */
@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    static final Set<StudentStatus> CURRENT = EnumSet.of(StudentStatus.ADMITTED, StudentStatus.ACTIVE);
    static final int MAX_RANGE_DAYS = 366;

    private final FeeService feeService;
    private final StudentRepository studentRepository;
    private final StudentAttendanceRepository attendanceRepository;
    private final AcademicClassRepository classRepository;
    private final AcademicYearRepository academicYearRepository;
    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenantExecution;
    private final TenantGuard tenantGuard;
    private final DatabaseProvisioningService databaseProvisioning;

    public ReportService(FeeService feeService, StudentRepository studentRepository,
                         StudentAttendanceRepository attendanceRepository, AcademicClassRepository classRepository,
                         AcademicYearRepository academicYearRepository, SchoolRepository schoolRepository,
                         TenantExecutionService tenantExecution, TenantGuard tenantGuard,
                         DatabaseProvisioningService databaseProvisioning) {
        this.feeService = feeService;
        this.studentRepository = studentRepository;
        this.attendanceRepository = attendanceRepository;
        this.classRepository = classRepository;
        this.academicYearRepository = academicYearRepository;
        this.schoolRepository = schoolRepository;
        this.tenantExecution = tenantExecution;
        this.tenantGuard = tenantGuard;
        this.databaseProvisioning = databaseProvisioning;
    }

    // ------------------------------------------------------------------ fees

    /**
     * Collection and dues for one academic year (the active one when none is given).
     * Outstanding includes late fines, matching what the fee screen and parents see.
     */
    public FeeReport feeReport(UUID schoolId, UUID academicYearId) {
        return feeReport(schoolId, academicYearId, null);
    }

    /** As above, limited to one class when {@code classId} is given (totals then cover that class only). */
    public FeeReport feeReport(UUID schoolId, UUID academicYearId, UUID classId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        FeeReport r = inSchool(schoolId, () -> buildFeeReport(schoolId, academicYearId, classId));
        boolean allowed = com.mgps.privacy.PersonalData.callerMaySeeIndividuals();
        List<FeeDueRow> dues = allowed
            ? r.dues().stream().map(d -> new FeeDueRow(d.studentId(), d.studentName(), d.admissionNumber(), d.classId(),
                d.className(), d.parentName(), com.mgps.privacy.PersonalData.maskPhone(d.parentPhone()), d.totalDue(),
                d.paid(), d.discount(), d.fine(), d.outstanding(), d.oldestDueDate())).toList()
            : List.of();
        return new FeeReport(r.academicYearId(), r.academicYearName(), r.classId(), r.expected(), r.collected(), r.discounted(),
            r.fines(), r.outstanding(), r.studentsWithDues(), r.classes(), dues, !allowed);
    }

    private FeeReport buildFeeReport(UUID schoolId, UUID academicYearId, UUID classFilter) {
        AcademicYear year = resolveYear(schoolId, academicYearId);
        UUID yearId = year != null ? year.getId() : null;

        List<StudentFeeDTO> lines = feeService.getSchoolFeeLines(schoolId, yearId);
        Map<UUID, List<StudentFeeDTO>> byStudent = lines.stream()
            .collect(Collectors.groupingBy(StudentFeeDTO::getStudentId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, Student> students = studentRepository.findAllById(byStudent.keySet()).stream()
            .collect(Collectors.toMap(Student::getId, Function.identity()));
        Map<UUID, String> classNames = classNames(schoolId);

        List<FeeDueRow> perStudent = new ArrayList<>();
        byStudent.forEach((studentId, fees) -> {
            Student s = students.get(studentId);
            BigDecimal outstanding = sum(fees, StudentFeeDTO::getOutstandingBalance);
            LocalDate oldestDue = fees.stream()
                .filter(f -> positive(f.getOutstandingBalance()) && f.getDueDate() != null)
                .map(StudentFeeDTO::getDueDate)
                .min(Comparator.naturalOrder())
                .orElse(null);
            UUID classId = s != null ? s.getClassId() : null;
            perStudent.add(new FeeDueRow(
                studentId,
                s != null ? fullName(s) : fees.get(0).getStudentName(),
                s != null ? s.getAdmissionNumber() : null,
                classId,
                classId != null ? classNames.getOrDefault(classId, "—") : "—",
                s != null ? s.getParentName() : null,
                s != null ? s.getParentPhone() : null,
                sum(fees, StudentFeeDTO::getTotalDueTillDate),
                sum(fees, StudentFeeDTO::getAmountPaid),
                sum(fees, StudentFeeDTO::getDiscountAmount),
                sum(fees, StudentFeeDTO::getFineAccrued),
                outstanding,
                oldestDue));
        });

        if (classFilter != null) {
            perStudent.removeIf(r -> !classFilter.equals(r.classId()));
        }
        Map<UUID, List<FeeDueRow>> byClass = perStudent.stream()
            .filter(r -> r.classId() != null)
            .collect(Collectors.groupingBy(FeeDueRow::classId));
        List<ClassFeeRow> classes = byClass.entrySet().stream()
            .map(e -> new ClassFeeRow(e.getKey(), classNames.getOrDefault(e.getKey(), "—"), e.getValue().size(),
                sum(e.getValue(), FeeDueRow::totalDue), sum(e.getValue(), FeeDueRow::paid),
                sum(e.getValue(), FeeDueRow::discount), sum(e.getValue(), FeeDueRow::fine),
                sum(e.getValue(), FeeDueRow::outstanding)))
            .sorted(Comparator.comparing(ClassFeeRow::className, String.CASE_INSENSITIVE_ORDER))
            .toList();

        List<FeeDueRow> dues = perStudent.stream()
            .filter(r -> positive(r.outstanding()))
            .sorted(Comparator.comparing(FeeDueRow::outstanding).reversed()
                .thenComparing(FeeDueRow::studentName, String.CASE_INSENSITIVE_ORDER))
            .toList();

        return new FeeReport(yearId, year != null ? year.getName() : null, classFilter,
            sum(perStudent, FeeDueRow::totalDue), sum(perStudent, FeeDueRow::paid),
            sum(perStudent, FeeDueRow::discount), sum(perStudent, FeeDueRow::fine),
            sum(perStudent, FeeDueRow::outstanding), dues.size(), classes, dues, false);
    }

    // ------------------------------------------------------------ attendance

    /**
     * Attendance per class over a date range, plus every current student whose
     * attendance is below {@code threshold} percent. Percent = present / days marked,
     * so leave counts as not present (same rule as the parent portal).
     */
    public AttendanceReport attendanceReport(UUID schoolId, LocalDate from, LocalDate to, Integer threshold) {
        return attendanceReport(schoolId, from, to, threshold, null);
    }

    public AttendanceReport attendanceReport(UUID schoolId, LocalDate from, LocalDate to, Integer threshold, UUID classId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        if (start.isAfter(end)) {
            throw new BusinessLogicException("'from' must be on or before 'to'");
        }
        if (ChronoUnit.DAYS.between(start, end) >= MAX_RANGE_DAYS) {
            throw new BusinessLogicException("Pick a range of at most one year");
        }
        int limit = threshold == null ? 75 : Math.max(0, Math.min(100, threshold));
        AttendanceReport r = inSchool(schoolId, () -> buildAttendanceReport(schoolId, start, end, limit, classId));
        boolean allowed = com.mgps.privacy.PersonalData.callerMaySeeIndividuals();
        java.util.function.Function<StudentAttendanceSummary, StudentAttendanceSummary> masked = s -> new StudentAttendanceSummary(
            s.studentId(), s.studentName(), s.admissionNumber(), s.className(), com.mgps.privacy.PersonalData.maskPhone(s.parentPhone()),
            s.present(), s.absent(), s.leave(), s.attendancePercent(), s.longestAbsentStreak(), s.currentAbsentStreak());
        List<StudentAttendanceSummary> low = allowed ? r.lowAttendance().stream().map(masked).toList() : List.of();
        List<StudentAttendanceSummary> streaks = allowed ? r.absentStreaks().stream().map(masked).toList() : List.of();
        return new AttendanceReport(r.from(), r.to(), classId, r.threshold(), r.overallPercent(), r.classes(), low, r.days(),
            !allowed, r.lowAttendanceCount(), streaks, r.absentStreakCount());
    }

    private AttendanceReport buildAttendanceReport(UUID schoolId, LocalDate start, LocalDate end, int limit) {
        return buildAttendanceReport(schoolId, start, end, limit, null);
    }

    private AttendanceReport buildAttendanceReport(UUID schoolId, LocalDate start, LocalDate end, int limit, UUID classFilter) {
        List<Student> students = new ArrayList<>(studentRepository.findBySchoolIdAndStatusIn(schoolId, CURRENT));
        if (classFilter != null) {
            students.removeIf(st -> !classFilter.equals(st.getClassId()));
        }
        Map<UUID, String> classNames = classNames(schoolId);
        List<StudentAttendance> records = students.isEmpty() ? List.of()
            : attendanceRepository.findByStudentIdInAndAttendanceDateBetween(
                students.stream().map(Student::getId).toList(), start, end);
        Map<UUID, List<StudentAttendance>> byStudent = records.stream()
            .collect(Collectors.groupingBy(StudentAttendance::getStudentId));

        List<ClassAttendanceSummary> classes = new ArrayList<>();
        students.stream()
            .filter(s -> s.getClassId() != null)
            .collect(Collectors.groupingBy(Student::getClassId))
            .forEach((classId, classStudents) -> {
                List<StudentAttendance> classRecords = classStudents.stream()
                    .flatMap(s -> byStudent.getOrDefault(s.getId(), List.of()).stream())
                    .toList();
                int[] c = count(classRecords);
                int days = (int) classRecords.stream().map(StudentAttendance::getAttendanceDate).distinct().count();
                classes.add(new ClassAttendanceSummary(classId, classNames.getOrDefault(classId, "—"),
                    classStudents.size(), days, c[0], c[1], c[2], percent(c[0], classRecords.size())));
            });
        classes.sort(Comparator.comparing(ClassAttendanceSummary::className, String.CASE_INSENSITIVE_ORDER));

        List<StudentAttendanceSummary> everyone = students.stream()
            .map(s -> {
                List<StudentAttendance> own = byStudent.getOrDefault(s.getId(), List.of());
                int[] c = count(own);
                int[] streak = absentStreaks(own);
                return new StudentAttendanceSummary(s.getId(), fullName(s), s.getAdmissionNumber(),
                    s.getClassId() != null ? classNames.getOrDefault(s.getClassId(), "—") : "—",
                    s.getParentPhone(), c[0], c[1], c[2], percent(c[0], own.size()), streak[0], streak[1]);
            })
            .toList();
        List<StudentAttendanceSummary> streaks = everyone.stream()
            .filter(r -> r.longestAbsentStreak() >= AttendanceReport.STREAK_DAYS)
            .sorted(Comparator.comparingInt(StudentAttendanceSummary::currentAbsentStreak).reversed()
                .thenComparing(Comparator.comparingInt(StudentAttendanceSummary::longestAbsentStreak).reversed())
                .thenComparing(StudentAttendanceSummary::studentName, String.CASE_INSENSITIVE_ORDER))
            .toList();
        List<StudentAttendanceSummary> low = everyone.stream()
            .filter(r -> r.present() + r.absent() + r.leave() > 0 && r.attendancePercent() < limit)
            .sorted(Comparator.comparingDouble(StudentAttendanceSummary::attendancePercent)
                .thenComparing(StudentAttendanceSummary::studentName, String.CASE_INSENSITIVE_ORDER))
            .toList();

        List<DayAttendance> days = records.stream()
            .collect(Collectors.groupingBy(StudentAttendance::getAttendanceDate, java.util.TreeMap::new, Collectors.toList()))
            .entrySet().stream()
            .map(e -> {
                int[] c = count(e.getValue());
                return new DayAttendance(e.getKey(), c[0], c[1], c[2], percent(c[0], e.getValue().size()));
            })
            .toList();

        int present = count(records)[0];
        return new AttendanceReport(start, end, classFilter, limit, percent(present, records.size()), classes, low, days, false,
            low.size(), streaks, streaks.size());
    }

    // ------------------------------------------------------------- franchise

    /**
     * One row per school for the franchise owner. A school whose database can't be
     * read gets a row with {@code error} set instead of failing the whole report.
     */
    public FranchiseReport franchiseReport() {
        return franchiseReport(null, null);
    }

    /** Attendance and fees received over [from, to] (default: the last 30 days); session totals as before. */
    public FranchiseReport franchiseReport(LocalDate from, LocalDate to) {
        return franchiseReport(from, to, null);
    }

    /** As above for just these branches (null: all), e.g. the ones an owner runs (#63). */
    public FranchiseReport franchiseReport(LocalDate from, LocalDate to, java.util.Set<UUID> only) {
        List<School> schools = tenantExecution.inMaster(schoolRepository::findAllWithSubscriptionPlan).stream()
            .filter(s -> only == null || only.contains(s.getId())).toList();
        LocalDate today = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : today.minusDays(29);
        if (start.isAfter(today)) throw new BusinessLogicException("'from' must be on or before 'to'");
        if (ChronoUnit.DAYS.between(start, today) >= MAX_RANGE_DAYS) throw new BusinessLogicException("Pick a range of at most one year");
        List<FranchiseSchoolRow> rows = new ArrayList<>();
        for (School school : schools) {
            String plan = school.getSubscriptionPlan() != null ? school.getSubscriptionPlan().getPlanName() : null;
            String status = school.getStatus() != null ? school.getStatus().name() : null;
            // A school whose database was never created (or was dropped) would make every
            // connection attempt wait for the pool timeout (~30s each). Check first.
            if (school.getDatabaseName() == null || !tenantExecution.inMaster(() -> databaseProvisioning.databaseExists(school.getDatabaseName()))) {
                rows.add(new FranchiseSchoolRow(school.getId(), school.getName(), school.getCity(), status, plan,
                    0, BigDecimal.ZERO, BigDecimal.ZERO, null, "School database not found", BigDecimal.ZERO));
                continue;
            }
            try {
                rows.add(tenantExecution.inTenant(school, () -> {
                    int active = studentRepository.findBySchoolIdAndStatusIn(school.getId(), CURRENT).size();
                    BigDecimal collected = BigDecimal.ZERO;
                    BigDecimal outstanding = BigDecimal.ZERO;
                    Optional<AcademicYear> year = academicYearRepository.findBySchoolIdAndIsActiveTrue(school.getId());
                    if (year.isPresent()) {
                        List<StudentFeeDTO> lines = feeService.getSchoolFeeLines(school.getId(), year.get().getId());
                        collected = sum(lines, StudentFeeDTO::getAmountPaid);
                        outstanding = sum(lines, StudentFeeDTO::getOutstandingBalance);
                    }
                    AttendanceReport att = active == 0 ? null : buildAttendanceReport(school.getId(), start, today, 0);
                    Double attendance = att == null || att.days().isEmpty() ? null : att.overallPercent();
                    BigDecimal received = buildCollections(school.getId(), start, today, null).total();
                    return new FranchiseSchoolRow(school.getId(), school.getName(), school.getCity(), status, plan,
                        active, collected, outstanding, attendance, null, received);
                }));
            } catch (RuntimeException ex) {
                log.warn("Franchise report: could not read school {} ({})", school.getId(), ex.getMessage());
                rows.add(new FranchiseSchoolRow(school.getId(), school.getName(), school.getCity(), status, plan,
                    0, BigDecimal.ZERO, BigDecimal.ZERO, null, "Could not read this school's data", BigDecimal.ZERO));
            }
        }
        rows.sort(Comparator.comparing(FranchiseSchoolRow::schoolName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return new FranchiseReport(LocalDateTime.now(), rows.size(),
            rows.stream().mapToInt(FranchiseSchoolRow::activeStudents).sum(),
            sum(rows, FranchiseSchoolRow::feeCollected), sum(rows, FranchiseSchoolRow::feeOutstanding), rows,
            start, today, sum(rows, FranchiseSchoolRow::collectedInRange));
    }

    // ----------------------------------------------------------- collections

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.fee.repository.FeePaymentRepository paymentRepository;

    void setPaymentRepository(com.mgps.fee.repository.FeePaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    /**
     * Fees received between {@code from} and {@code to} (inclusive): by day, by payment mode,
     * by class, and every receipt. Optionally one class only.
     */
    public CollectionsReport collectionsReport(UUID schoolId, LocalDate from, LocalDate to, UUID classId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.withDayOfMonth(1);
        if (start.isAfter(end)) throw new BusinessLogicException("'from' must be on or before 'to'");
        if (ChronoUnit.DAYS.between(start, end) >= MAX_RANGE_DAYS) throw new BusinessLogicException("Pick a range of at most one year");
        CollectionsReport r = inSchool(schoolId, () -> buildCollections(schoolId, start, end, classId));
        boolean allowed = com.mgps.privacy.PersonalData.callerMaySeeIndividuals();
        return allowed ? r : new CollectionsReport(r.from(), r.to(), r.classId(), r.total(), r.payments(), r.children(),
            r.days(), r.modes(), r.classes(), List.of(), true);
    }

    private CollectionsReport buildCollections(UUID schoolId, LocalDate start, LocalDate end, UUID classFilter) {
        Map<UUID, String> classNames = classNames(schoolId);
        List<PaymentRow> rows = (paymentRepository == null ? List.<Object[]>of()
            : paymentRepository.findPaymentRows(schoolId, start.atStartOfDay(), end.plusDays(1).atStartOfDay()))
            .stream()
            .map(o -> {
                UUID classId = (UUID) o[9];
                String name = (Objects.toString(o[6], "") + " " + Objects.toString(o[7], "")).trim();
                return new PaymentRow((String) o[0], (LocalDateTime) o[1], modeLabel((String) o[2]), (BigDecimal) o[3],
                    (String) o[4], (UUID) o[5], name, (String) o[8], classId,
                    classId != null ? classNames.getOrDefault(classId, "—") : "—", (String) o[10]);
            })
            .filter(r -> classFilter == null || classFilter.equals(r.classId()))
            .toList();
        List<CollectionDay> days = rows.stream()
            .collect(Collectors.groupingBy(r -> r.paidAt().toLocalDate(), java.util.TreeMap::new, Collectors.toList()))
            .entrySet().stream()
            .map(e -> new CollectionDay(e.getKey(), sum(e.getValue(), PaymentRow::amount), e.getValue().size()))
            .toList();
        List<ModeTotal> modes = rows.stream()
            .collect(Collectors.groupingBy(PaymentRow::mode, LinkedHashMap::new, Collectors.toList()))
            .entrySet().stream()
            .map(e -> new ModeTotal(e.getKey(), sum(e.getValue(), PaymentRow::amount), e.getValue().size()))
            .sorted(Comparator.comparing(ModeTotal::amount).reversed())
            .toList();
        List<ClassCollection> classes = rows.stream()
            .filter(r -> r.classId() != null)
            .collect(Collectors.groupingBy(PaymentRow::classId))
            .entrySet().stream()
            .map(e -> new ClassCollection(e.getKey(), classNames.getOrDefault(e.getKey(), "—"), sum(e.getValue(), PaymentRow::amount),
                e.getValue().size(), (int) e.getValue().stream().map(PaymentRow::studentId).distinct().count()))
            .sorted(Comparator.comparing(ClassCollection::className, String.CASE_INSENSITIVE_ORDER))
            .toList();
        int children = (int) rows.stream().map(PaymentRow::studentId).distinct().count();
        return new CollectionsReport(start, end, classFilter, sum(rows, PaymentRow::amount), rows.size(), children,
            days, modes, classes, rows, false);
    }

    private static String modeLabel(String mode) {
        if (mode == null || mode.isBlank()) return "Not recorded";
        String m = mode.trim().toUpperCase();
        return switch (m) {
            case "CASH" -> "Cash";
            case "UPI" -> "UPI";
            case "CHEQUE", "CHECK" -> "Cheque";
            case "CARD" -> "Card";
            case "BANK_TRANSFER", "NEFT", "IMPS", "RTGS" -> "Bank transfer";
            case "ONLINE" -> "Online";
            default -> m.charAt(0) + m.substring(1).toLowerCase().replace('_', ' ');
        };
    }

    /**
     * {longest, current} runs of consecutive marked days absent. Days with no mark (holidays,
     * weekends, register not taken) don't break or extend a run; leave breaks it.
     */
    static int[] absentStreaks(List<StudentAttendance> records) {
        List<StudentAttendance> sorted = records.stream()
            .sorted(Comparator.comparing(StudentAttendance::getAttendanceDate)).toList();
        int longest = 0, run = 0;
        for (StudentAttendance r : sorted) {
            run = r.getStatus() == AttendanceStatus.ABSENT ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return new int[]{longest, run};
    }

    // --------------------------------------------------------------- helpers

    /**
     * School staff arrive already bound to their school's database. A super admin
     * has no tenant on the request, so run the read inside that school's database.
     */
    private <T> T inSchool(UUID schoolId, Supplier<T> action) {
        if (TenantContext.isSet()) {
            return action.get();
        }
        School school = tenantExecution.inMaster(() -> schoolRepository.findById(schoolId))
            .orElseThrow(() -> new BusinessLogicException("School not found"));
        return tenantExecution.inTenant(school, action);
    }

    private AcademicYear resolveYear(UUID schoolId, UUID academicYearId) {
        if (academicYearId != null) {
            return academicYearRepository.findById(academicYearId)
                .filter(y -> schoolId.equals(y.getSchoolId()))
                .orElseThrow(() -> new BusinessLogicException("Academic year not found for this school"));
        }
        return academicYearRepository.findBySchoolIdAndIsActiveTrue(schoolId).orElse(null);
    }

    private Map<UUID, String> classNames(UUID schoolId) {
        return classRepository.findBySchoolId(schoolId).stream()
            .collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName, (a, b) -> a));
    }

    private static int[] count(List<StudentAttendance> records) {
        int[] c = new int[3];
        for (StudentAttendance r : records) {
            // Late and half-day children came to school, so they count as present here.
            if (com.mgps.student.attendance.AttendanceRules.cameToSchool(r.getStatus())) c[0]++;
            else if (r.getStatus() == AttendanceStatus.ABSENT) c[1]++;
            else if (r.getStatus() == AttendanceStatus.LEAVE) c[2]++;
        }
        return c;
    }

    static double percent(int part, int total) {
        return total == 0 ? 0.0 : Math.round(part * 1000.0 / total) / 10.0;
    }

    private static String fullName(Student s) {
        return (Objects.toString(s.getFirstName(), "") + " " + Objects.toString(s.getLastName(), "")).trim();
    }

    private static boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private static <T> BigDecimal sum(List<T> items, Function<T, BigDecimal> getter) {
        return items.stream().map(getter).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
