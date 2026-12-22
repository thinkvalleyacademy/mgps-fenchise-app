package com.mgps.student.service;

import com.mgps.academic.entity.AcademicClass;
import com.mgps.academic.entity.AcademicSection;
import com.mgps.academic.entity.AcademicYear;
import com.mgps.academic.repository.AcademicClassRepository;
import com.mgps.academic.repository.AcademicSectionRepository;
import com.mgps.academic.repository.AcademicYearRepository;
import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.fee.entity.FeeStructure;
import com.mgps.fee.service.FeeService;
import com.mgps.tenant.TenantGuard;
import com.mgps.student.dto.StudentDtos.*;
import com.mgps.student.entity.*;
import com.mgps.student.repository.StudentDocumentRepository;
import com.mgps.student.repository.StudentAttendanceRepository;
import com.mgps.student.repository.StudentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@Transactional
public class StudentService {

    private final StudentRepository studentRepository;
    private final StudentDocumentRepository documentRepository;
    private final StudentAttendanceRepository attendanceRepository;
    private final AcademicYearRepository academicYearRepository;
    private final AcademicClassRepository academicClassRepository;
    private final AcademicSectionRepository academicSectionRepository;
    private final FeeService feeService;
    private final TenantGuard tenantGuard;

    /** Holiday/term calendar; optional so plain unit tests can build the service without it. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.calendar.SchoolCalendarService calendar;

    public void setCalendar(com.mgps.calendar.SchoolCalendarService calendar) {
        this.calendar = calendar;
    }


    /** Optional so plain unit tests can build the service without it; always present at runtime. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.access.AccessScopeService accessScope;

    /** Edit window, who marked, change log and parent notices (#71). Optional for unit tests. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.student.attendance.AttendanceTracker attendanceTracker;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.student.attendance.AttendanceChangeRepository attendanceChanges;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.alerts.ParentAlertService parentAlerts;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.enquiry.service.EnquiryService enquiryService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.student.leave.LeaveService leaveService;

    public void setAttendanceTracker(com.mgps.student.attendance.AttendanceTracker tracker) {
        this.attendanceTracker = tracker;
    }

    private void assertClassInScope(UUID classId) {
        if (accessScope != null && classId != null) {
            accessScope.assertClassAccessible(classId);
        }
    }

    public StudentService(StudentRepository studentRepository,
                          StudentDocumentRepository documentRepository,
                          StudentAttendanceRepository attendanceRepository,
                          AcademicYearRepository academicYearRepository,
                          AcademicClassRepository academicClassRepository,
                          AcademicSectionRepository academicSectionRepository,
                          FeeService feeService) {
        this(studentRepository, documentRepository, attendanceRepository, academicYearRepository,
            academicClassRepository, academicSectionRepository, feeService, null);
    }

    @Autowired
    public StudentService(StudentRepository studentRepository,
                          StudentDocumentRepository documentRepository,
                          StudentAttendanceRepository attendanceRepository,
                          AcademicYearRepository academicYearRepository,
                          AcademicClassRepository academicClassRepository,
                          AcademicSectionRepository academicSectionRepository,
                          FeeService feeService,
                          TenantGuard tenantGuard) {
        this.studentRepository = studentRepository;
        this.documentRepository = documentRepository;
        this.attendanceRepository = attendanceRepository;
        this.academicYearRepository = academicYearRepository;
        this.academicClassRepository = academicClassRepository;
        this.academicSectionRepository = academicSectionRepository;
        this.feeService = feeService;
        this.tenantGuard = tenantGuard != null ? tenantGuard : new TenantGuard();
    }

    @Autowired(required = false)
    private com.mgps.student.repository.StudentDetailsRepository detailsRepository;

    // Optional so the service still starts in slices without JPA; the checks that use it skip when it is absent.
    @Autowired(required = false)
    private jakarta.persistence.EntityManager entityManager;

    /**
     * Admission numbers run in order within each session: ADM/2026-27/0001, 0002, ...
     * The counter row is bumped atomically, so two admissions at once never share a number.
     */
    String nextAdmissionNumber(UUID schoolId, AcademicYear year) {
        if (entityManager == null || year == null || year.getName() == null) {
            return randomUnusedNumber(schoolId);
        }
        String label = year.getName().trim();
        for (int attempt = 0; attempt < 50; attempt++) {
            Number n = (Number) entityManager.createNativeQuery(
                    "INSERT INTO student_admission_counters (school_id, session_label, last_number) VALUES (:s, :l, 1) "
                        + "ON CONFLICT (school_id, session_label) DO UPDATE SET last_number = student_admission_counters.last_number + 1 "
                        + "RETURNING last_number")
                .setParameter("s", schoolId).setParameter("l", label).getSingleResult();
            String candidate = String.format("ADM/%s/%04d", label, n.intValue());
            if (!studentRepository.existsByAdmissionNumber(candidate)) {
                return candidate;
            }
        }
        return randomUnusedNumber(schoolId);
    }

    private String randomUnusedNumber(UUID schoolId) {
        String n = generateAdmissionNumber(schoolId);
        while (studentRepository.existsByAdmissionNumber(n)) n = generateAdmissionNumber(schoolId);
        return n;
    }

    /** Normalised to 10 digits where it is an Indian mobile number, so siblings match. */
    static String cleanPhone(String v) {
        if (v == null || com.mgps.privacy.PersonalData.isMasked(v)) return v;
        String d = v.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return d.length() == 10 ? d : v.trim();
    }

    private static com.mgps.student.dto.StudentDetailsDto cleanDetailPhones(com.mgps.student.dto.StudentDetailsDto d) {
        if (d == null) return null;
        return new com.mgps.student.dto.StudentDetailsDto(d.parentRelation(), d.guardian2Name(), cleanPhone(d.guardian2Phone()),
            d.guardian2Relation(), d.emergencyName(), cleanPhone(d.emergencyPhone()), d.emergencyRelation(), d.pickupPeople(),
            d.bloodGroup(), d.allergies(), d.immunisationStatus(), d.immunisationNotes(), d.previousSchool(), d.transportMode(),
            d.transportRoute());
    }

    private void saveDetails(UUID studentId, com.mgps.student.dto.StudentDetailsDto dto) {
        if (detailsRepository == null || dto == null) return;
        com.mgps.student.entity.StudentDetails d = detailsRepository.findById(studentId)
            .orElseGet(() -> new com.mgps.student.entity.StudentDetails(studentId));
        d.apply(cleanDetailPhones(dto));
        detailsRepository.save(d);
    }

    static final java.util.Set<String> BLOOD_GROUPS = java.util.Set.of("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");

    private static void validateDetails(com.mgps.student.dto.StudentDetailsDto d) {
        if (d == null) return;
        if (d.bloodGroup() != null && !d.bloodGroup().isBlank() && !BLOOD_GROUPS.contains(d.bloodGroup().trim().toUpperCase())) {
            throw new com.mgps.common.exception.BusinessLogicException("Blood group should be one of A+, A-, B+, B-, AB+, AB-, O+, O-");
        }
        for (String phone : new String[] { d.guardian2Phone(), d.emergencyPhone() }) {
            if (phone != null && !phone.isBlank() && !com.mgps.privacy.PersonalData.isMasked(phone)
                && cleanPhone(phone).replaceAll("\\D", "").length() < 10) {
                throw new com.mgps.common.exception.BusinessLogicException("Phone number '" + phone.trim() + "' should have 10 digits");
            }
        }
    }

    public StudentResponse admitStudent(StudentAdmissionRequest request) {
        if (request.getSchoolId() == null) {
            throw new com.mgps.common.exception.BusinessLogicException("schoolId is required");
        }
        if (request.getClassId() == null) {
            throw new com.mgps.common.exception.BusinessLogicException("Choose the class the student is joining");
        }
        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        UUID yearId = request.getAcademicYearId();
        if (yearId == null) {
            yearId = academicYearRepository.findBySchoolIdAndIsActiveTrue(request.getSchoolId())
                .map(AcademicYear::getId)
                .orElseThrow(() -> new ResourceNotFoundException("No active academic year found. Please activate one first."));
        }

        validateAcademicRefs(yearId, request.getClassId(), request.getSectionId(), request.getSchoolId());
        validateDetails(request.getDetails());
        if (request.getEnquiryId() != null && enquiryService != null) {
            enquiryService.checkConvertible(request.getEnquiryId(), request.getSchoolId());
        }
        if (request.getFirstName() == null || request.getFirstName().isBlank()) {
            throw new com.mgps.common.exception.BusinessLogicException("Enter the child's first name");
        }

        AcademicYear year = academicYearRepository.findById(yearId).orElse(null);
        AcademicClass joining = academicClassRepository.findById(request.getClassId()).orElse(null);
        String ageProblem = year == null ? null : ClassLadder.eligibilityProblem(joining, request.getDateOfBirth(), year.getStartDate());
        if (request.getDateOfBirth() != null && request.getDateOfBirth().isAfter(LocalDate.now())) {
            throw new com.mgps.common.exception.BusinessLogicException("Date of birth is in the future");
        }
        if (ageProblem != null && !Boolean.TRUE.equals(request.getAgeOverride())) {
            throw new com.mgps.common.exception.BusinessLogicException(ageProblem + ". Check the date of birth, or choose “admit anyway”.");
        }

        String admissionNumber = nextAdmissionNumber(request.getSchoolId(), year);

        Student student = new Student(
            UUID.randomUUID(),
            request.getSchoolId(),
            admissionNumber,
            request.getFirstName(),
            request.getLastName(),
            request.getDateOfBirth(),
            request.getGender(),
            request.getEmail(),
            request.getPhone(),
            request.getAddress(),
            request.getParentName(),
            cleanPhone(request.getParentPhone()),
            request.getMedicalInfo(),
            request.getPhotoUrl(),
            yearId,
            request.getClassId(),
            request.getSectionId(),
            LocalDate.now(),
            null,
            StudentStatus.ADMITTED,
            null,
            null
        );

        Student saved = studentRepository.save(student);
        saveDetails(saved.getId(), request.getDetails());
        if (ageProblem != null && activityLogService != null) {
            activityLogService.recordByCurrentUser(saved.getSchoolId(), "ADMISSION_AGE_OVERRIDE", "STUDENT", saved.getId(),
                java.util.Map.of("admissionNumber", admissionNumber, "reason", ageProblem));
        }

        // --- Automatic Fee Assignment ---
        if (request.getFeeStructureIds() != null && !request.getFeeStructureIds().isEmpty()) {
            for (UUID structureId : request.getFeeStructureIds()) {
                feeService.assignFeeToStudent(saved.getId(), structureId);
            }
        } else {
            List<FeeStructure> defaults = feeService.getDefaultStructures(request.getSchoolId(), yearId, request.getClassId());
            for (FeeStructure fs : defaults) {
                feeService.assignFeeToStudent(saved.getId(), fs.getId());
            }
        }

        // Admitted from an enquiry (#56): link the record and mark the enquiry admitted.
        if (request.getEnquiryId() != null && enquiryService != null) {
            enquiryService.markAdmitted(request.getEnquiryId(), saved.getSchoolId(), saved.getId(), admissionNumber,
                (nullSafe(saved.getFirstName()) + " " + nullSafe(saved.getLastName())).trim());
        }

        return map(saved);
    }

    public StudentResponse updateStudent(UUID studentId, StudentUpdateRequest request) {
        Student student = getStudentEntity(studentId);
        validateDetails(request.getDetails());
        applyUpdate(student, request);
        Student saved = studentRepository.save(student);
        saveDetails(saved.getId(), request.getDetails());
        return getStudent(saved.getId());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.audit.ActivityLogService activityLogService;

    public void deleteStudent(UUID studentId) {
        Student student = getStudentEntity(studentId);
        String history = historyOf(studentId);
        if (history != null) {
            // Deleting would take fee receipts, attendance and marks with it, and can't be undone.
            throw new BusinessLogicException(student.getFirstName() + " already has " + history
                + ". Mark them as left instead: that keeps their records and can be reversed.");
        }
        studentRepository.deleteById(studentId);
        if (activityLogService != null) {
            java.util.Map<String, Object> details = new java.util.HashMap<>();
            details.put("admissionNumber", student.getAdmissionNumber());
            activityLogService.recordByCurrentUser(student.getSchoolId(), "STUDENT_DELETED", "STUDENT", studentId, details);
        }
    }

    /** What would be lost by deleting this child, or null when nothing (an admission made by mistake). */
    private String historyOf(UUID studentId) {
        if (entityManager == null) {
            return null;
        }
        java.util.List<String> found = new java.util.ArrayList<>();
        if (count("SELECT count(*) FROM fee_payments p JOIN student_fees f ON f.id = p.student_fee_id WHERE f.student_id = ?1", studentId) > 0) {
            found.add("fee payments");
        }
        if (count("SELECT count(*) FROM student_attendance_records WHERE student_id = ?1", studentId) > 0) {
            found.add("attendance");
        }
        if (count("SELECT count(*) FROM marks WHERE student_id = ?1", studentId) > 0) {
            found.add("marks");
        }
        return found.isEmpty() ? null : String.join(" and ", found) + " on record";
    }

    private long count(String sql, UUID studentId) {
        try {
            return ((Number) entityManager.createNativeQuery(sql).setParameter(1, studentId).getSingleResult()).longValue();
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /** Full contact numbers for one child, for office staff calling the family. Every reveal is logged. */
    public java.util.Map<String, String> revealContact(UUID studentId) {
        Student student = getStudentEntity(studentId);
        if (activityLogService != null) {
            activityLogService.recordByCurrentUser(student.getSchoolId(), "CONTACT_REVEALED", "STUDENT", studentId,
                java.util.Map.of("admissionNumber", String.valueOf(student.getAdmissionNumber())));
        }
        java.util.Map<String, String> contact = new java.util.HashMap<>();
        contact.put("parentName", student.getParentName());
        contact.put("parentPhone", student.getParentPhone());
        contact.put("phone", student.getPhone());
        return contact;
    }

    /**
     * Other children sharing a guardian phone (main or second guardian). Phones are encrypted
     * at rest with a random IV, so the match is done here on the decrypted, normalised numbers.
     */
    private java.util.List<Sibling> findSiblings(Student s, com.mgps.student.entity.StudentDetails d) {
        java.util.Set<String> phones = new java.util.HashSet<>();
        addPhone(phones, s.getParentPhone());
        if (d != null) addPhone(phones, d.getGuardian2Phone());
        if (phones.isEmpty()) return java.util.List.of();
        java.util.List<Student> others = studentRepository.findBySchoolId(s.getSchoolId(), Pageable.unpaged()).getContent().stream()
            .filter(o -> !o.getId().equals(s.getId())).toList();
        java.util.Map<UUID, com.mgps.student.entity.StudentDetails> otherDetails = detailsRepository
            .findAllById(others.stream().map(Student::getId).toList()).stream()
            .collect(Collectors.toMap(com.mgps.student.entity.StudentDetails::getStudentId, x -> x));
        return others.stream().filter(o -> {
                java.util.Set<String> theirs = new java.util.HashSet<>();
                addPhone(theirs, o.getParentPhone());
                com.mgps.student.entity.StudentDetails od = otherDetails.get(o.getId());
                if (od != null) addPhone(theirs, od.getGuardian2Phone());
                return theirs.stream().anyMatch(phones::contains);
            })
            .map(o -> new Sibling(o.getId(), (o.getFirstName() + " " + (o.getLastName() == null ? "" : o.getLastName())).trim(),
                o.getClassId() == null ? null : academicClassRepository.findById(o.getClassId()).map(AcademicClass::getName).orElse(null),
                o.getAdmissionNumber(), o.getStatus() == null ? null : o.getStatus().name()))
            .toList();
    }

    private static void addPhone(java.util.Set<String> into, String phone) {
        if (phone == null) return;
        String d = phone.replaceAll("\\D", "");
        if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        if (d.length() >= 10) into.add(d.substring(d.length() - 10));
    }

    /** One child with the full record: details and siblings. */
    public StudentResponse getStudent(UUID studentId) {
        Student s = getStudentEntity(studentId);
        StudentResponse r = map(s);
        if (detailsRepository != null) {
            com.mgps.student.entity.StudentDetails d = detailsRepository.findById(studentId).orElse(null);
            r.setDetails(d != null ? d.toDto() : null);
            r.setSiblings(findSiblings(s, d));
        }
        return r;
    }

    public Page<StudentResponse> getStudentsBySchool(UUID schoolId, Pageable pageable) {
        tenantGuard.assertSchoolAccessible(schoolId);
        return studentRepository.findBySchoolId(schoolId, pageable).map(this::map);
    }

    public List<StudentResponse> getStudentsByClass(UUID schoolId, UUID classId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        assertClassInScope(classId);
        return studentRepository.findBySchoolIdAndClassId(schoolId, classId).stream().map(this::map).collect(Collectors.toList());
    }

    public StudentResponse assignClass(UUID studentId, StudentAssignmentRequest request) {
        validateAcademicRefs(request.getAcademicYearId(), request.getClassId(), request.getSectionId(), null);
        Student student = getStudentEntity(studentId);
        student.setAcademicYearId(request.getAcademicYearId());
        student.setClassId(request.getClassId());
        student.setSectionId(request.getSectionId());
        student.setStatus(StudentStatus.ACTIVE);
        return map(studentRepository.save(student));
    }

    public StudentResponse promoteStudent(UUID studentId, StudentPromotionRequest request) {
        validateAcademicRefs(request.getAcademicYearId(), request.getClassId(), request.getSectionId(), null);
        Student student = getStudentEntity(studentId);
        student.setAcademicYearId(request.getAcademicYearId());
        student.setClassId(request.getClassId());
        student.setSectionId(request.getSectionId());
        student.setStatus(StudentStatus.ACTIVE);
        return map(studentRepository.save(student));
    }

    public StudentResponse transferStudent(UUID studentId, StudentTransferRequest request) {
        Student student = getStudentEntity(studentId);
        student.setStatus(request.getStatus() != null ? StudentStatus.valueOf(request.getStatus().toUpperCase()) : StudentStatus.TRANSFERRED);
        student.setTransferDate(request.getTransferDate() != null ? request.getTransferDate() : LocalDate.now());
        return map(studentRepository.save(student));
    }

    public StudentAttendanceResponse markAttendance(UUID studentId, StudentAttendanceRequest request) {
        Student student = getStudentEntity(studentId);
        LocalDate attendanceDate = request.getAttendanceDate() != null ? request.getAttendanceDate() : today();
        if (attendanceTracker != null) {
            attendanceTracker.assertRegisterOpen(attendanceDate);
        } else if (attendanceDate.isAfter(LocalDate.now())) {
            throw new com.mgps.common.exception.BusinessLogicException("Attendance cannot be marked for a future date");
        }
        if (calendar != null) {
            calendar.assertOpen(student.getSchoolId(), attendanceDate, "Attendance isn't taken on closed days.");
        }
        com.mgps.student.attendance.AttendanceRules.Mark mark = com.mgps.student.attendance.AttendanceRules.normalise(
            request.getStatus(), request.getAbsenceReason(), request.getArrivedAt(), request.getRemarks());
        java.util.Optional<StudentAttendance> found = attendanceRepository.findByStudentIdAndAttendanceDate(studentId, attendanceDate);
        StudentAttendance attendance = found.orElseGet(() -> new StudentAttendance(UUID.randomUUID(), studentId, attendanceDate, mark.status(), null, null, null));
        applyMark(student.getSchoolId(), attendance, found.isEmpty(), mark);
        StudentAttendanceResponse saved = mapAttendance(attendanceRepository.save(attendance));
        if (attendanceTracker != null) attendanceTracker.afterSave(student.getSchoolId(), attendanceDate, List.of(studentId));
        return saved;
    }

    private LocalDate today() {
        return attendanceTracker != null ? attendanceTracker.today() : LocalDate.now();
    }

    /** Applies a teacher's mark; with the tracker the change log and "marked by" are kept too. */
    private void applyMark(UUID schoolId, StudentAttendance record, boolean isNew, com.mgps.student.attendance.AttendanceRules.Mark mark) {
        if (attendanceTracker != null) {
            attendanceTracker.apply(schoolId, record, isNew, mark, null, false, attendanceTracker.me(), attendanceTracker.myName());
        } else {
            record.setStatus(mark.status());
            record.setAbsenceReason(mark.reason());
            record.setArrivedAt(mark.arrivedAt());
            record.setRemarks(mark.remarks());
        }
    }

    /**
     * Attendance register for every active student of a class on a given day.
     * Students with no record for that day come back with a null status.
     */
    @Transactional(readOnly = true)
    public ClassAttendanceSheet getClassAttendance(UUID schoolId, UUID classId, LocalDate date) {
        tenantGuard.assertSchoolAccessible(schoolId);
        if (schoolId == null || classId == null) {
            throw new com.mgps.common.exception.BusinessLogicException("schoolId and classId are required");
        }
        assertClassInScope(classId);
        LocalDate attendanceDate = date != null ? date : LocalDate.now();
        List<Student> students = studentRepository.findBySchoolIdAndClassId(schoolId, classId).stream()
            .filter(s -> s.getStatus() == null || s.getStatus() == StudentStatus.ACTIVE || s.getStatus() == StudentStatus.ADMITTED)
            .sorted(java.util.Comparator.comparing((Student s) -> nullSafe(s.getFirstName()))
                .thenComparing(s -> nullSafe(s.getLastName())))
            .collect(Collectors.toList());

        java.util.Map<UUID, StudentAttendance> byStudent = students.isEmpty()
            ? java.util.Map.of()
            : attendanceRepository.findByStudentIdInAndAttendanceDate(
                    students.stream().map(Student::getId).collect(Collectors.toList()), attendanceDate)
                .stream()
                .collect(Collectors.toMap(StudentAttendance::getStudentId, a -> a, (a, b) -> a));

        ClassAttendanceSheet sheet = new ClassAttendanceSheet();
        sheet.setClassId(classId);
        sheet.setAttendanceDate(attendanceDate);
        if (calendar != null) {
            com.mgps.calendar.SchoolCalendarService.DayInfo day = calendar.day(schoolId, attendanceDate);
            sheet.setClosed(!day.open());
            sheet.setClosedReason(day.reason());
        }
        java.util.Map<UUID, String> sectionNames = new java.util.HashMap<>();
        List<UUID> sectionIds = students.stream().map(Student::getSectionId)
            .filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        if (!sectionIds.isEmpty()) {
            academicSectionRepository.findAllById(sectionIds)
                .forEach(section -> sectionNames.put(section.getId(), section.getName()));
        }
        java.util.Set<UUID> changedIds = attendanceChanges == null || students.isEmpty() ? java.util.Set.of()
            : attendanceChanges.findByStudentIdInAndAttendanceDate(students.stream().map(Student::getId).toList(), attendanceDate).stream()
                .map(com.mgps.student.attendance.AttendanceChange::getStudentId).collect(Collectors.toSet());
        java.util.Map<UUID, com.mgps.student.leave.LeaveService.LeaveBrief> leaveOn = leaveService == null || students.isEmpty()
            ? java.util.Map.of() : leaveService.openOn(students.stream().map(Student::getId).toList(), attendanceDate);
        List<ClassAttendanceRow> rows = new java.util.ArrayList<>();
        for (Student student : students) {
            ClassAttendanceRow row = new ClassAttendanceRow();
            row.setStudentId(student.getId());
            row.setAdmissionNumber(student.getAdmissionNumber());
            row.setStudentName((nullSafe(student.getFirstName()) + " " + nullSafe(student.getLastName())).trim());
            row.setSectionName(student.getSectionId() != null ? sectionNames.get(student.getSectionId()) : null);
            row.setLeave(leaveOn.get(student.getId()));
            StudentAttendance record = byStudent.get(student.getId());
            if (record != null) {
                row.setStatus(record.getStatus());
                row.setRemarks(record.getRemarks());
                row.setAbsenceReason(record.getAbsenceReason());
                row.setArrivedAt(record.getArrivedAt());
                row.setMarkedByName(record.getMarkedByName());
                row.setMarkedAt(record.getUpdatedAt());
                row.setParentContactedAt(record.getParentContactedAt());
                row.setChanged(changedIds.contains(student.getId()));
                if (parentAlerts != null && (record.getStatus() == AttendanceStatus.ABSENT || record.getStatus() == AttendanceStatus.LATE)) {
                    row.setParentNotified(parentAlerts.noticeSent(student.getId(), attendanceDate, record.getStatus()));
                }
            }
            rows.add(row);
        }
        sheet.setRows(rows);
        sheet.setPresentCount((int) rows.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count());
        sheet.setAbsentCount((int) rows.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count());
        sheet.setLeaveCount((int) rows.stream().filter(r -> r.getStatus() == AttendanceStatus.LEAVE).count());
        sheet.setUnmarkedCount((int) rows.stream().filter(r -> r.getStatus() == null).count());
        sheet.setLateCount((int) rows.stream().filter(r -> r.getStatus() == AttendanceStatus.LATE).count());
        sheet.setHalfDayCount((int) rows.stream().filter(r -> r.getStatus() == AttendanceStatus.HALF_DAY).count());
        sheet.setEditableUntil(com.mgps.student.attendance.AttendanceRules.editableUntil(attendanceDate));
        sheet.setEditable(com.mgps.student.attendance.AttendanceRules.withinWindow(attendanceDate, today()));
        sheet.setCanCorrect(attendanceTracker != null && attendanceTracker.isLead());
        sheet.setNoticeTime(com.mgps.alerts.ParentAlertService.DAILY_RUN.toString());
        return sheet;
    }

    /**
     * Saves attendance for many students of one class in a single call. Re-submitting the
     * same day overwrites earlier marks. Every student must belong to the given school and class.
     */
    @Transactional
    public ClassAttendanceSheet markClassAttendance(ClassAttendanceRequest request) {
        if (request == null || request.getSchoolId() == null || request.getClassId() == null) {
            throw new com.mgps.common.exception.BusinessLogicException("schoolId and classId are required");
        }
        tenantGuard.assertSchoolAccessible(request.getSchoolId());
        assertClassInScope(request.getClassId());
        LocalDate attendanceDate = request.getAttendanceDate() != null ? request.getAttendanceDate() : today();
        if (attendanceTracker != null) {
            attendanceTracker.assertRegisterOpen(attendanceDate);
        } else if (attendanceDate.isAfter(LocalDate.now())) {
            throw new com.mgps.common.exception.BusinessLogicException("Attendance cannot be marked for a future date");
        }
        if (calendar != null) {
            calendar.assertOpen(request.getSchoolId(), attendanceDate, "Attendance isn't taken on closed days.");
        }
        List<ClassAttendanceEntry> entries = request.getEntries() != null ? request.getEntries() : List.of();

        java.util.Set<UUID> classStudentIds = studentRepository
            .findBySchoolIdAndClassId(request.getSchoolId(), request.getClassId()).stream()
            .map(Student::getId)
            .collect(Collectors.toSet());

        java.util.Map<UUID, StudentAttendance> existing = classStudentIds.isEmpty()
            ? java.util.Map.of()
            : attendanceRepository.findByStudentIdInAndAttendanceDate(classStudentIds, attendanceDate).stream()
                .collect(Collectors.toMap(StudentAttendance::getStudentId, a -> a, (a, b) -> a));

        List<StudentAttendance> toSave = new java.util.ArrayList<>();
        for (ClassAttendanceEntry entry : entries) {
            if (entry.getStudentId() == null || entry.getStatus() == null) {
                throw new com.mgps.common.exception.BusinessLogicException("Each entry needs a studentId and a status");
            }
            if (!classStudentIds.contains(entry.getStudentId())) {
                throw new com.mgps.common.exception.BusinessLogicException("Student " + entry.getStudentId() + " is not in this class");
            }
            com.mgps.student.attendance.AttendanceRules.Mark mark = com.mgps.student.attendance.AttendanceRules.normalise(
                entry.getStatus(), entry.getAbsenceReason(), entry.getArrivedAt(), entry.getRemarks());
            StudentAttendance record = existing.get(entry.getStudentId());
            boolean isNew = record == null;
            if (isNew) {
                record = new StudentAttendance(UUID.randomUUID(), entry.getStudentId(), attendanceDate, mark.status(), null, null, null);
            }
            applyMark(request.getSchoolId(), record, isNew, mark);
            toSave.add(record);
        }
        attendanceRepository.saveAll(toSave);
        if (attendanceTracker != null) {
            attendanceTracker.afterSave(request.getSchoolId(), attendanceDate, toSave.stream()
                .filter(r -> r.getStatus() == AttendanceStatus.ABSENT || r.getStatus() == AttendanceStatus.LATE)
                .map(StudentAttendance::getStudentId).toList());
        }
        return getClassAttendance(request.getSchoolId(), request.getClassId(), attendanceDate);
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    public AttendanceSummaryResponse getAttendanceSummary(UUID studentId) {
        getStudentEntity(studentId);
        List<StudentAttendance> records = attendanceRepository.findByStudentId(studentId);
        AttendanceSummaryResponse summary = new AttendanceSummaryResponse();
        summary.setStudentId(studentId);
        summary.setTotalDays(records.size());
        summary.setPresentDays((int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.PRESENT).count());
        summary.setAbsentDays((int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.ABSENT).count());
        summary.setLeaveDays((int) records.stream().filter(r -> r.getStatus() == AttendanceStatus.LEAVE).count());
        // Late counts as a full day and half day as half (see AttendanceRules).
        summary.setAttendancePercentage(com.mgps.student.attendance.AttendanceRules.percent(
            records.stream().map(StudentAttendance::getStatus).toList()));
        return summary;
    }

    public StudentDocumentResponse uploadDocument(UUID studentId, StudentDocumentUploadRequest request) {
        Student student = getStudentEntity(studentId);
        StudentDocument document = new StudentDocument(
            UUID.randomUUID(),
            studentId,
            student.getSchoolId(),
            request.getDocumentType(),
            request.getDocumentNumber(),
            request.getFileName(),
            request.getFileUrl(),
            request.getRemarks(),
            java.time.LocalDateTime.now(),
            null,
            null
        );
        return mapDocument(documentRepository.save(document));
    }

    public List<StudentDocumentResponse> getDocuments(UUID studentId) {
        getStudentEntity(studentId);
        return documentRepository.findByStudentIdOrderByUploadedAtDesc(studentId).stream()
            .map(this::mapDocument)
            .collect(Collectors.toList());
    }

    public TransferCertificateResponse generateTransferCertificate(UUID studentId) {
        Student student = getStudentEntity(studentId);
        TransferCertificateResponse response = new TransferCertificateResponse();
        response.setCertificateNumber(generateCertificateNumber(student));
        response.setStudentId(student.getId());
        response.setSchoolId(student.getSchoolId());
        response.setStudentName(student.getFirstName() + " " + student.getLastName());
        response.setAdmissionNumber(student.getAdmissionNumber());
        response.setAcademicYearId(student.getAcademicYearId());
        response.setClassId(student.getClassId());
        response.setSectionId(student.getSectionId());
        response.setIssueDate(LocalDate.now());
        response.setTransferDate(student.getTransferDate() != null ? student.getTransferDate() : LocalDate.now());
        response.setStatus(student.getStatus());
        response.setParentName(student.getParentName());
        response.setDateOfBirth(student.getDateOfBirth());
        return response;
    }

    private void validateAcademicRefs(UUID academicYearId, UUID classId, UUID sectionId, UUID schoolId) {
        AcademicYear academicYear = academicYearRepository.findById(academicYearId)
            .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));
        AcademicClass academicClass = academicClassRepository.findById(classId)
            .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        if (sectionId != null) {
            academicSectionRepository.findById(sectionId)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found"));
        }
        if (schoolId != null && !academicYear.getSchoolId().equals(schoolId) && !academicClass.getSchoolId().equals(schoolId)) {
            throw new ResourceNotFoundException("Academic references do not belong to this school");
        }
    }

    private Student getStudentEntity(UUID studentId) {
        return studentRepository.findById(studentId)
            .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
    }

    private String generateAdmissionNumber(UUID schoolId) {
        String schoolSeed = schoolId != null ? schoolId.toString().replace("-", "").substring(0, 6).toUpperCase() : "SCH";
        int random = ThreadLocalRandom.current().nextInt(1000, 9999);
        return "ADM-" + schoolSeed + "-" + random;
    }

    private void applyUpdate(Student student, StudentUpdateRequest request) {
        if (request.getFirstName() != null) student.setFirstName(request.getFirstName());
        if (request.getLastName() != null) student.setLastName(request.getLastName());
        if (request.getDateOfBirth() != null) student.setDateOfBirth(request.getDateOfBirth());
        if (request.getGender() != null) student.setGender(request.getGender());
        if (request.getEmail() != null) student.setEmail(request.getEmail());
        // Phones go out masked; a masked value sent back unchanged must not overwrite the real one.
        if (request.getPhone() != null && !com.mgps.privacy.PersonalData.isMasked(request.getPhone())) student.setPhone(request.getPhone());
        if (request.getAddress() != null) student.setAddress(request.getAddress());
        if (request.getParentName() != null) student.setParentName(request.getParentName());
        if (request.getParentPhone() != null && !com.mgps.privacy.PersonalData.isMasked(request.getParentPhone())) student.setParentPhone(cleanPhone(request.getParentPhone()));
        if (request.getMedicalInfo() != null) student.setMedicalInfo(request.getMedicalInfo());
        if (request.getPhotoUrl() != null) student.setPhotoUrl(request.getPhotoUrl());
    }

    private StudentResponse map(Student student) {
        StudentResponse response = new StudentResponse();
        response.setStudentId(student.getId());
        response.setSchoolId(student.getSchoolId());
        response.setAdmissionNumber(student.getAdmissionNumber());
        response.setFirstName(student.getFirstName());
        response.setLastName(student.getLastName());
        response.setDateOfBirth(student.getDateOfBirth());
        response.setGender(student.getGender());
        response.setEmail(student.getEmail());
        response.setPhone(com.mgps.privacy.PersonalData.maskPhone(student.getPhone()));
        response.setAddress(student.getAddress());
        response.setParentName(student.getParentName());
        response.setParentPhone(com.mgps.privacy.PersonalData.maskPhone(student.getParentPhone()));
        response.setMedicalInfo(student.getMedicalInfo());
        response.setPhotoUrl(student.getPhotoUrl());
        response.setAcademicYearId(student.getAcademicYearId());
        response.setClassId(student.getClassId());
        response.setSectionId(student.getSectionId());
        if (student.getClassId() != null) {
            academicClassRepository.findById(student.getClassId())
                .map(AcademicClass::getName)
                .ifPresent(response::setClassName);
        }
        if (student.getSectionId() != null) {
            academicSectionRepository.findById(student.getSectionId())
                .map(AcademicSection::getName)
                .ifPresent(response::setSectionName);
        }
        response.setAdmissionDate(student.getAdmissionDate());
        response.setTransferDate(student.getTransferDate());
        response.setStatus(student.getStatus());
        response.setCreatedAt(student.getCreatedAt());
        response.setUpdatedAt(student.getUpdatedAt());
        return response;
    }

    private StudentAttendanceResponse mapAttendance(StudentAttendance attendance) {
        StudentAttendanceResponse response = new StudentAttendanceResponse();
        response.setAttendanceId(attendance.getId());
        response.setStudentId(attendance.getStudentId());
        response.setAttendanceDate(attendance.getAttendanceDate());
        response.setStatus(attendance.getStatus());
        response.setRemarks(attendance.getRemarks());
        response.setCreatedAt(attendance.getCreatedAt());
        response.setUpdatedAt(attendance.getUpdatedAt());
        return response;
    }

    private StudentDocumentResponse mapDocument(StudentDocument document) {
        StudentDocumentResponse response = new StudentDocumentResponse();
        response.setDocumentId(document.getId());
        response.setStudentId(document.getStudentId());
        response.setSchoolId(document.getSchoolId());
        response.setDocumentType(document.getDocumentType());
        response.setDocumentNumber(document.getDocumentNumber());
        response.setFileName(document.getFileName());
        response.setFileUrl(document.getFileUrl());
        response.setRemarks(document.getRemarks());
        response.setUploadedAt(document.getUploadedAt());
        response.setCreatedAt(document.getCreatedAt());
        response.setUpdatedAt(document.getUpdatedAt());
        return response;
    }

    private String generateCertificateNumber(Student student) {
        String seed = student.getAdmissionNumber() != null ? student.getAdmissionNumber().replace("-", "") : student.getId().toString().replace("-", "");
        String shortSeed = seed.substring(0, Math.min(8, seed.length())).toUpperCase();
        return "TC-" + shortSeed + "-" + LocalDate.now().toString().replace("-", "");
    }

    public static class StudentAttendanceResponse {
        private UUID attendanceId;
        private UUID studentId;
        private LocalDate attendanceDate;
        private AttendanceStatus status;
        private String remarks;
        private java.time.LocalDateTime createdAt;
        private java.time.LocalDateTime updatedAt;

        public UUID getAttendanceId() { return attendanceId; }
        public void setAttendanceId(UUID attendanceId) { this.attendanceId = attendanceId; }
        public UUID getStudentId() { return studentId; }
        public void setStudentId(UUID studentId) { this.studentId = studentId; }
        public LocalDate getAttendanceDate() { return attendanceDate; }
        public void setAttendanceDate(LocalDate attendanceDate) { this.attendanceDate = attendanceDate; }
        public AttendanceStatus getStatus() { return status; }
        public void setStatus(AttendanceStatus status) { this.status = status; }
        public String getRemarks() { return remarks; }
        public void setRemarks(String remarks) { this.remarks = remarks; }
        public java.time.LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(java.time.LocalDateTime createdAt) { this.createdAt = createdAt; }
        public java.time.LocalDateTime getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(java.time.LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    }
}
