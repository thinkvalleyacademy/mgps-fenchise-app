package com.mgps.examination.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.examination.dto.ExamDtos.*;
import com.mgps.examination.entity.Exam;
import com.mgps.examination.entity.ExamStatus;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.tenant.TenantGuard;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class ExamService {

    private final ExamRepository examRepository;
    private final TenantGuard tenantGuard;


    /** Optional so plain unit tests can build the service without it; always present at runtime. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.access.AccessScopeService accessScope;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.audit.ActivityLogService activityLogService;

    @Autowired(required = false)
    private com.mgps.examination.repository.ExamScheduleRepository scheduleRepository;
    @Autowired(required = false)
    private com.mgps.examination.repository.ExamMarkRepository markRepository;
    @Autowired(required = false)
    private com.mgps.examination.repository.ExamProgressReportRepository reportRepository;
    @Autowired(required = false)
    private com.mgps.student.repository.StudentRepository studentRepository;

    /** Marks and reports counted against the children now in the exam's class. */
    record Coverage(int students, int papers, int marksEntered, int marksExpected, int reportsWritten) {
        int marksMissing() { return Math.max(0, marksExpected - marksEntered); }
    }

    Coverage coverage(Exam exam) {
        if (scheduleRepository == null || markRepository == null || reportRepository == null
            || studentRepository == null || exam.getClassId() == null) {
            return null;
        }
        java.util.Set<UUID> kids = studentRepository.findBySchoolIdAndClassId(exam.getSchoolId(), exam.getClassId()).stream()
            .map(com.mgps.student.entity.Student::getId).collect(Collectors.toSet());
        java.util.Set<UUID> papers = scheduleRepository.findByExamId(exam.getId()).stream()
            .map(com.mgps.examination.entity.ExamSchedule::getId).collect(Collectors.toSet());
        // A child counts once per paper: a mark or "absent" both mean the teacher has dealt with them.
        long entered = markRepository.findByExamId(exam.getId()).stream()
            .filter(m -> kids.contains(m.getStudentId()) && papers.contains(m.getExamScheduleId())
                && (m.isAbsent() || m.getMarksObtained() != null))
            .map(m -> m.getExamScheduleId() + ":" + m.getStudentId()).distinct().count();
        long reports = reportRepository.findByExamId(exam.getId()).stream()
            .map(com.mgps.examination.entity.ExamProgressReport::getStudentId).filter(kids::contains).distinct().count();
        return new Coverage(kids.size(), papers.size(), (int) entered, kids.size() * papers.size(), (int) reports);
    }

    /**
     * Marks and progress reports can change only while an exam is scheduled. Once it is
     * completed (or cancelled) they are locked for everyone until a school admin reopens it.
     */
    static void assertOpenForMarks(Exam exam) {
        if (exam.getStatus() == ExamStatus.COMPLETED) {
            throw new BusinessLogicException("This exam is completed, so marks and reports are locked. "
                + "Ask the school admin to reopen it if something needs correcting.");
        }
        if (exam.getStatus() == ExamStatus.CANCELLED) {
            throw new BusinessLogicException("This exam was cancelled, so marks and reports can't be changed.");
        }
    }

    private void assertClassInScope(UUID classId) {
        if (accessScope != null && classId != null) {
            accessScope.assertClassAccessible(classId);
        }
    }

    public ExamService(ExamRepository examRepository) {
        this(examRepository, null);
    }

    @Autowired
    public ExamService(ExamRepository examRepository, TenantGuard tenantGuard) {
        this.examRepository = examRepository;
        this.tenantGuard = tenantGuard != null ? tenantGuard : new TenantGuard();
    }

    public ExamResponse createExam(ExamRequest request) {
        if (request.getSchoolId() == null || request.getAcademicYearId() == null || request.getName() == null) {
            throw new BusinessLogicException("schoolId, academicYearId and name are required");
        }
        tenantGuard.assertSchoolAccessible(request.getSchoolId());

        Exam exam = new Exam(
            UUID.randomUUID(),
            request.getSchoolId(),
            request.getAcademicYearId(),
            request.getClassId(),
            request.getName(),
            request.getExamType(),
            request.getStartDate(),
            request.getEndDate(),
            ExamStatus.SCHEDULED
        );
        return map(examRepository.save(exam));
    }

    public List<ExamResponse> getExams(UUID schoolId, UUID academicYearId) {
        tenantGuard.assertSchoolAccessible(schoolId);
        List<Exam> exams = academicYearId != null
            ? examRepository.findBySchoolIdAndAcademicYearId(schoolId, academicYearId)
            : examRepository.findBySchoolId(schoolId);
        if (accessScope != null) {
            exams = accessScope.filterByClass(exams, Exam::getClassId);
        }
        return exams.stream().map(this::map).collect(Collectors.toList());
    }

    public ExamResponse getExam(UUID examId) {
        return map(getExamEntity(examId));
    }

    public ExamResponse updateStatus(UUID examId, ExamStatusUpdateRequest request) {
        if (request.getStatus() == null) {
            throw new BusinessLogicException("status is required");
        }
        Exam exam = getExamEntity(examId);
        ExamStatus previous = exam.getStatus();
        if (request.getStatus() == ExamStatus.COMPLETED && previous != ExamStatus.COMPLETED) {
            Coverage c = coverage(exam);
            if (c != null && c.marksMissing() > 0) {
                throw new BusinessLogicException(c.marksMissing() + " of " + c.marksExpected()
                    + " marks are still to enter. Enter a mark or tick absent for every child in every paper, then complete the exam.");
            }
        }
        exam.setStatus(request.getStatus());
        Exam saved = examRepository.save(exam);
        if (previous != request.getStatus()) {
            recordStatusChange(saved, previous);
        }
        return map(saved);
    }

    private void recordStatusChange(Exam exam, ExamStatus previous) {
        if (activityLogService == null) {
            return;
        }
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        UUID actorId = auth != null && auth.getPrincipal() instanceof com.mgps.user.security.AuthenticatedUser user
            ? user.getUserId() : null;
        String action = previous == ExamStatus.COMPLETED && exam.getStatus() == ExamStatus.SCHEDULED
            ? "EXAM_REOPENED" : "EXAM_STATUS_CHANGED";
        java.util.Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("exam", exam.getName());
        details.put("from", previous != null ? previous.name() : null);
        details.put("to", exam.getStatus().name());
        try {
            activityLogService.record(exam.getSchoolId(), actorId, auth != null ? auth.getName() : null,
                action, "EXAM", exam.getId(), details);
        } catch (RuntimeException ex) {
            // An audit failure must not undo the status change the admin asked for.
            org.slf4j.LoggerFactory.getLogger(ExamService.class).warn("Could not record {} for exam {}", action, exam.getId(), ex);
        }
    }

    Exam getExamEntity(UUID examId) {
        Exam exam = examRepository.findById(examId)
            .orElseThrow(() -> new ResourceNotFoundException("Exam not found"));
        tenantGuard.assertSchoolAccessible(exam.getSchoolId());
        assertClassInScope(exam.getClassId());
        return exam;
    }

    private ExamResponse map(Exam exam) {
        ExamResponse response = new ExamResponse();
        response.setExamId(exam.getId());
        response.setSchoolId(exam.getSchoolId());
        response.setAcademicYearId(exam.getAcademicYearId());
        response.setClassId(exam.getClassId());
        response.setName(exam.getName());
        response.setExamType(exam.getExamType());
        response.setStartDate(exam.getStartDate());
        response.setEndDate(exam.getEndDate());
        response.setStatus(exam.getStatus());
        response.setCreatedAt(exam.getCreatedAt());
        response.setUpdatedAt(exam.getUpdatedAt());
        Coverage c = coverage(exam);
        if (c != null) {
            response.setStudents(c.students());
            response.setPapers(c.papers());
            response.setMarksEntered(c.marksEntered());
            response.setMarksExpected(c.marksExpected());
            response.setReportsWritten(c.reportsWritten());
        }
        return response;
    }
}
