package com.mgps.report;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.enquiry.EnquiryRules;
import com.mgps.enquiry.entity.Enquiry;
import com.mgps.enquiry.repository.EnquiryRepository;
import com.mgps.school.entity.School;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.staff.entity.StaffAttendanceRecord;
import com.mgps.staff.entity.StaffLeaveApplication;
import com.mgps.staff.entity.StaffLeaveStatus;
import com.mgps.staff.entity.StaffMember;
import com.mgps.staff.entity.StaffStatus;
import com.mgps.staff.repository.StaffAttendanceRepository;
import com.mgps.staff.repository.StaffLeaveRepository;
import com.mgps.staff.repository.StaffMemberRepository;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantExecutionService;
import com.mgps.tenant.TenantGuard;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Admissions, student strength and staff over a date range for one school (#64):
 * who joined and left, how enquiries turned into admissions, and staff presence and leave.
 */
@Service
public class PeopleReportService {

    public record ClassStrength(String className, int children, int boys, int girls, int joined, int left) {}
    public record MonthCount(String month, int admitted, int left, int enquiries) {}
    public record StageCount(String stage, String label, int count) {}
    public record SourceCount(String source, int enquiries, int admitted) {}
    public record StaffRow(String name, String designation, String status, int present, int halfDay, int absent, int onLeave, int leaveDaysApproved) {}
    public record PeopleReport(LocalDate from, LocalDate to,
                               int children, int boys, int girls, int joined, int left,
                               List<ClassStrength> classes, List<MonthCount> months,
                               int enquiries, int enquiriesAdmitted, int enquiriesLost, double conversionPercent,
                               List<StageCount> stages, List<SourceCount> sources, Map<String, Integer> lostReasons,
                               int staff, int staffActive, Map<String, Integer> staffByDesignation, List<StaffRow> staffRows,
                               int staffDaysMarked, double staffPresencePercent, Map<String, Integer> leaveDaysByType, int pendingLeave) {}

    private static final List<StudentStatus> ENROLLED = List.of(StudentStatus.ACTIVE, StudentStatus.ADMITTED);
    private static final List<StudentStatus> LEFT = List.of(StudentStatus.TRANSFERRED, StudentStatus.DROPPED_OUT, StudentStatus.GRADUATED);

    private final StudentRepository students;
    private final AcademicClassRepository classes;
    private final StaffMemberRepository staff;
    private final StaffAttendanceRepository staffAttendance;
    private final StaffLeaveRepository staffLeave;
    private final EnquiryRepository enquiries;
    private final SchoolRepository schools;
    private final TenantExecutionService tenants;
    private final TenantGuard tenantGuard;

    public PeopleReportService(StudentRepository students, AcademicClassRepository classes, StaffMemberRepository staff,
                               StaffAttendanceRepository staffAttendance, StaffLeaveRepository staffLeave, EnquiryRepository enquiries,
                               SchoolRepository schools, TenantExecutionService tenants, TenantGuard tenantGuard) {
        this.students = students;
        this.classes = classes;
        this.staff = staff;
        this.staffAttendance = staffAttendance;
        this.staffLeave = staffLeave;
        this.enquiries = enquiries;
        this.schools = schools;
        this.tenants = tenants;
        this.tenantGuard = tenantGuard;
    }

    public PeopleReport report(UUID schoolId, LocalDate from, LocalDate to) {
        tenantGuard.assertSchoolAccessible(schoolId);
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusMonths(5).withDayOfMonth(1);
        if (start.isAfter(end)) throw new BusinessLogicException("'from' must be on or before 'to'");
        if (ChronoUnit.DAYS.between(start, end) > 400) throw new BusinessLogicException("Pick a range of at most one year");

        School school = tenants.inMaster(() -> schools.findById(schoolId)).orElseThrow(() -> new BusinessLogicException("School not found"));
        // Enquiries live in master; everything else in the school's own database.
        List<Enquiry> enq = tenants.inMaster(() -> enquiries.findBySchoolIdInOrderByCreatedAtDesc(List.of(schoolId))).stream()
            .filter(e -> e.getCreatedAt() != null && inRange(e.getCreatedAt().toLocalDate(), start, end)).toList();
        PeopleReport r = tenants.inTenant(school, () -> build(schoolId, start, end, enq));
        if (com.mgps.privacy.PersonalData.callerMaySeeIndividuals()) return r;
        // Head office sees the totals, not named staff.
        return new PeopleReport(r.from(), r.to(), r.children(), r.boys(), r.girls(), r.joined(), r.left(), r.classes(), r.months(),
            r.enquiries(), r.enquiriesAdmitted(), r.enquiriesLost(), r.conversionPercent(), r.stages(), r.sources(), r.lostReasons(),
            r.staff(), r.staffActive(), r.staffByDesignation(), List.of(), r.staffDaysMarked(), r.staffPresencePercent(), r.leaveDaysByType(), r.pendingLeave());
    }

    private PeopleReport build(UUID schoolId, LocalDate start, LocalDate end, List<Enquiry> enq) {
        List<Student> all = students.findBySchoolIdAndStatusIn(schoolId, EnumSet.allOf(StudentStatus.class));
        List<Student> enrolled = all.stream().filter(s -> ENROLLED.contains(s.getStatus())).toList();
        List<Student> joined = all.stream().filter(s -> s.getAdmissionDate() != null && inRange(s.getAdmissionDate(), start, end)).toList();
        List<Student> left = all.stream().filter(s -> LEFT.contains(s.getStatus()) && s.getTransferDate() != null && inRange(s.getTransferDate(), start, end)).toList();

        Map<UUID, String> classNames = classes.findAllById(all.stream().map(Student::getClassId).filter(Objects::nonNull).collect(Collectors.toSet()))
            .stream().collect(Collectors.toMap(AcademicClass::getId, AcademicClass::getName, (a, b) -> a));
        Map<String, List<Student>> byClass = new TreeMap<>();
        enrolled.forEach(s -> byClass.computeIfAbsent(classNames.getOrDefault(s.getClassId(), "No class"), k -> new ArrayList<>()).add(s));
        joined.forEach(s -> byClass.computeIfAbsent(classNames.getOrDefault(s.getClassId(), "No class"), k -> new ArrayList<>()));
        List<ClassStrength> classRows = byClass.entrySet().stream().map(e -> new ClassStrength(e.getKey(), e.getValue().size(),
            count(e.getValue(), Gender.MALE), count(e.getValue(), Gender.FEMALE),
            (int) joined.stream().filter(s -> e.getKey().equals(classNames.getOrDefault(s.getClassId(), "No class"))).count(),
            (int) left.stream().filter(s -> e.getKey().equals(classNames.getOrDefault(s.getClassId(), "No class"))).count())).toList();

        List<MonthCount> months = new ArrayList<>();
        for (YearMonth m = YearMonth.from(start); !m.isAfter(YearMonth.from(end)); m = m.plusMonths(1)) {
            YearMonth mm = m;
            months.add(new MonthCount(m.toString(),
                (int) joined.stream().filter(s -> YearMonth.from(s.getAdmissionDate()).equals(mm)).count(),
                (int) left.stream().filter(s -> YearMonth.from(s.getTransferDate()).equals(mm)).count(),
                (int) enq.stream().filter(e -> YearMonth.from(e.getCreatedAt()).equals(mm)).count()));
        }

        Map<String, Integer> stageCounts = new LinkedHashMap<>();
        EnquiryRules.STAGES.forEach(st -> stageCounts.put(st, 0));
        enq.forEach(e -> stageCounts.merge(EnquiryRules.stage(e.getStatus()), 1, Integer::sum));
        List<StageCount> stages = stageCounts.entrySet().stream()
            .map(e -> new StageCount(e.getKey(), EnquiryRules.STAGE_LABEL.getOrDefault(e.getKey(), e.getKey()), e.getValue())).toList();
        int admitted = stageCounts.getOrDefault("ADMITTED", 0);
        int lost = stageCounts.getOrDefault("CLOSED", 0);
        Map<String, int[]> src = new TreeMap<>();
        enq.forEach(e -> {
            int[] c = src.computeIfAbsent(e.getSource() == null || e.getSource().isBlank() ? "Not recorded" : e.getSource(), k -> new int[2]);
            c[0]++;
            if ("ADMITTED".equals(EnquiryRules.stage(e.getStatus()))) c[1]++;
        });
        List<SourceCount> sources = src.entrySet().stream().map(e -> new SourceCount(e.getKey(), e.getValue()[0], e.getValue()[1]))
            .sorted(Comparator.comparingInt(SourceCount::enquiries).reversed()).toList();
        Map<String, Integer> lostReasons = new TreeMap<>();
        enq.stream().filter(e -> "CLOSED".equals(EnquiryRules.stage(e.getStatus())))
            .forEach(e -> lostReasons.merge(e.getLostReason() == null || e.getLostReason().isBlank() ? "Not given" : e.getLostReason(), 1, Integer::sum));

        List<StaffMember> team = staff.findBySchoolId(schoolId);
        List<UUID> ids = team.stream().map(StaffMember::getId).toList();
        List<StaffAttendanceRecord> marks = ids.isEmpty() ? List.of() : staffAttendance.findByAttendanceDateBetweenAndStaffIdIn(start, end, ids);
        List<StaffLeaveApplication> leave = staffLeave.findBySchoolIdOrderByCreatedAtDesc(schoolId);
        Map<String, Integer> byDesignation = new TreeMap<>();
        team.stream().filter(m -> m.getStatus() != StaffStatus.RESIGNED && m.getStatus() != StaffStatus.INACTIVE)
            .forEach(m -> byDesignation.merge(m.getDesignation() == null || m.getDesignation().isBlank() ? "Not set" : m.getDesignation(), 1, Integer::sum));
        Map<String, Integer> leaveByType = new TreeMap<>();
        List<StaffRow> rows = new ArrayList<>();
        for (StaffMember m : team) {
            List<StaffAttendanceRecord> mine = marks.stream().filter(r -> m.getId().equals(r.getStaffId())).toList();
            int approvedDays = 0;
            for (StaffLeaveApplication l : leave) {
                if (!m.getId().equals(l.getStaffId()) || l.getStatus() != StaffLeaveStatus.APPROVED) continue;
                int days = overlapDays(l.getStartDate(), l.getEndDate(), start, end);
                if (days <= 0) continue;
                approvedDays += days;
                leaveByType.merge(l.getLeaveType() == null ? "OTHER" : l.getLeaveType().name(), days, Integer::sum);
            }
            rows.add(new StaffRow(((m.getFirstName() == null ? "" : m.getFirstName()) + " " + (m.getLastName() == null ? "" : m.getLastName())).trim(),
                m.getDesignation(), m.getStatus() == null ? null : m.getStatus().name(),
                countStatus(mine, "PRESENT"), countStatus(mine, "HALF_DAY"), countStatus(mine, "ABSENT"), countStatus(mine, "ON_LEAVE"), approvedDays));
        }
        rows.sort(Comparator.comparing(StaffRow::name));
        double presence = marks.isEmpty() ? 0 : Math.round((marks.stream().mapToDouble(r -> switch (r.getStatus()) {
            case PRESENT -> 1.0; case HALF_DAY -> 0.5; default -> 0.0; }).sum() / marks.size()) * 1000) / 10.0;
        int pending = (int) leave.stream().filter(l -> l.getStatus() == StaffLeaveStatus.PENDING).count();

        return new PeopleReport(start, end, enrolled.size(), count(enrolled, Gender.MALE), count(enrolled, Gender.FEMALE), joined.size(), left.size(),
            classRows, months, enq.size(), admitted, lost, enq.isEmpty() ? 0 : Math.round(admitted * 1000.0 / enq.size()) / 10.0,
            stages, sources, lostReasons,
            team.size(), (int) team.stream().filter(m -> m.getStatus() == null || m.getStatus() == StaffStatus.ACTIVE).count(), byDesignation, rows,
            marks.size(), presence, leaveByType, pending);
    }

    private static boolean inRange(LocalDate d, LocalDate from, LocalDate to) {
        return !d.isBefore(from) && !d.isAfter(to);
    }

    private static int count(List<Student> list, Gender g) {
        return (int) list.stream().filter(s -> s.getGender() == g).count();
    }

    private static int countStatus(List<StaffAttendanceRecord> list, String status) {
        return (int) list.stream().filter(r -> r.getStatus() != null && r.getStatus().name().equals(status)).count();
    }

    static int overlapDays(LocalDate a1, LocalDate a2, LocalDate b1, LocalDate b2) {
        if (a1 == null) return 0;
        LocalDate e = a2 == null ? a1 : a2;
        LocalDate s = a1.isAfter(b1) ? a1 : b1;
        LocalDate t = e.isBefore(b2) ? e : b2;
        return s.isAfter(t) ? 0 : (int) ChronoUnit.DAYS.between(s, t) + 1;
    }
}
