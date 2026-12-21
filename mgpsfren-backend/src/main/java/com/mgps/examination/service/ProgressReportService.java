package com.mgps.examination.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.examination.dto.ExamDtos.*;
import com.mgps.examination.entity.Exam;
import com.mgps.examination.entity.ExamProgressReport;
import com.mgps.examination.entity.SkillRating;
import com.mgps.examination.repository.ExamProgressReportRepository;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.student.entity.Student;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Descriptive progress reports (skill ratings + teacher remarks) per student per exam.
 * Used on its own for preschool classes, or next to numeric marks for older classes.
 */
@Service
@Transactional
public class ProgressReportService {

    /** Default skill areas for Play, Nursery, LKG and UKG. Schools may send others. */
    public static final List<String> DEFAULT_SKILL_AREAS = List.of(
        "Language and communication",
        "Early numeracy",
        "Fine motor skills",
        "Gross motor skills",
        "Social and emotional",
        "Creativity and expression",
        "General awareness"
    );

    /** Default four-point rating scale, highest first. */
    public static final List<String> DEFAULT_RATING_SCALE = List.of(
        "Excellent", "Good", "Developing", "Needs support"
    );

    private static final int MAX_SKILL_AREAS = 20;

    private final ExamRepository examRepository;
    private final ExamProgressReportRepository reportRepository;
    private final StudentRepository studentRepository;
    private final TenantGuard tenantGuard;


    /** Optional so plain unit tests can build the service without it; always present at runtime. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.access.AccessScopeService accessScope;

    private void assertClassInScope(UUID classId) {
        if (accessScope != null && classId != null) {
            accessScope.assertClassAccessible(classId);
        }
    }

    public ProgressReportService(ExamRepository examRepository,
                                 ExamProgressReportRepository reportRepository,
                                 StudentRepository studentRepository,
                                 TenantGuard tenantGuard) {
        this.examRepository = examRepository;
        this.reportRepository = reportRepository;
        this.studentRepository = studentRepository;
        this.tenantGuard = tenantGuard;
    }

    @Transactional(readOnly = true)
    public ProgressReportTemplate getTemplate() {
        return new ProgressReportTemplate(DEFAULT_SKILL_AREAS, DEFAULT_RATING_SCALE);
    }

    /** Creates or replaces the report for one student in one exam. */
    public ProgressReportResponse saveReport(UUID examId, UUID studentId, ProgressReportRequest request, UUID enteredBy) {
        if (request == null) {
            throw new BusinessLogicException("Report body is required");
        }
        Exam exam = getAccessibleExam(examId);
        ExamService.assertOpenForMarks(exam);
        Student student = studentRepository.findById(studentId)
            .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        if (exam.getSchoolId() != null && !exam.getSchoolId().equals(student.getSchoolId())) {
            throw new BusinessLogicException("Student does not belong to this exam's school");
        }
        if (exam.getClassId() != null && !exam.getClassId().equals(student.getClassId())) {
            throw new BusinessLogicException("Student is not in this exam's class");
        }

        List<SkillRatingItem> items = request.getRatings() != null ? request.getRatings() : List.of();
        if (items.size() > MAX_SKILL_AREAS) {
            throw new BusinessLogicException("At most " + MAX_SKILL_AREAS + " skill areas per report");
        }
        Set<String> seen = new HashSet<>();
        for (SkillRatingItem item : items) {
            if (isBlank(item.getSkillArea()) || isBlank(item.getRating())) {
                throw new BusinessLogicException("Each rating needs a skill area and a rating");
            }
            if (!seen.add(item.getSkillArea().trim().toLowerCase())) {
                throw new BusinessLogicException("Skill area listed twice: " + item.getSkillArea().trim());
            }
        }
        if (items.isEmpty() && isBlank(request.getOverallRemarks())) {
            throw new BusinessLogicException("Add at least one rating or an overall remark");
        }

        ExamProgressReport report = reportRepository.findByExamIdAndStudentId(examId, studentId)
            .orElseGet(() -> new ExamProgressReport(UUID.randomUUID(), examId, studentId));
        report.setOverallRemarks(trimToNull(request.getOverallRemarks()));
        report.setEnteredBy(enteredBy);
        report.getRatings().clear();
        for (int i = 0; i < items.size(); i++) {
            SkillRatingItem item = items.get(i);
            report.getRatings().add(new SkillRating(item.getSkillArea().trim(), item.getRating().trim(),
                trimToNull(item.getComment()), i));
        }
        return map(reportRepository.save(report));
    }

    @Transactional(readOnly = true)
    public List<ProgressReportResponse> getReportsForExam(UUID examId) {
        getAccessibleExam(examId);
        return reportRepository.findByExamId(examId).stream().map(this::map).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ProgressReportResponse getReport(UUID examId, UUID studentId) {
        getAccessibleExam(examId);
        return reportRepository.findByExamIdAndStudentId(examId, studentId)
            .map(this::map)
            .orElseThrow(() -> new ResourceNotFoundException("No progress report for this student yet"));
    }

    private Exam getAccessibleExam(UUID examId) {
        Exam exam = examRepository.findById(examId)
            .orElseThrow(() -> new ResourceNotFoundException("Exam not found"));
        tenantGuard.assertSchoolAccessible(exam.getSchoolId());
        assertClassInScope(exam.getClassId());
        return exam;
    }

    private ProgressReportResponse map(ExamProgressReport report) {
        ProgressReportResponse response = new ProgressReportResponse();
        response.setReportId(report.getId());
        response.setExamId(report.getExamId());
        response.setStudentId(report.getStudentId());
        response.setOverallRemarks(report.getOverallRemarks());
        response.setEnteredBy(report.getEnteredBy());
        response.setUpdatedAt(report.getUpdatedAt());
        response.setRatings(report.getRatings().stream().map(r -> {
            SkillRatingItem item = new SkillRatingItem();
            item.setSkillArea(r.getSkillArea());
            item.setRating(r.getRating());
            item.setComment(r.getComment());
            return item;
        }).collect(Collectors.toList()));
        return response;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        return isBlank(value) ? null : value.trim();
    }
}
