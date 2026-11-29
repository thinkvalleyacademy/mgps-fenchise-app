package com.mgps.examination.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.examination.dto.ExamDtos.*;
import com.mgps.examination.entity.Exam;
import com.mgps.examination.entity.ExamProgressReport;
import com.mgps.examination.entity.ExamStatus;
import com.mgps.examination.entity.SkillRating;
import com.mgps.examination.repository.ExamProgressReportRepository;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProgressReportServiceTest {

    @Mock private ExamRepository examRepository;
    @Mock private ExamProgressReportRepository reportRepository;
    @Mock private StudentRepository studentRepository;
    @Mock private TenantGuard tenantGuard;

    @InjectMocks
    private ProgressReportService service;

    private final UUID schoolId = UUID.randomUUID();
    private final UUID classId = UUID.randomUUID();
    private final UUID teacherId = UUID.randomUUID();
    private Exam exam;
    private Student student;

    @BeforeEach
    void setUp() {
        exam = new Exam(UUID.randomUUID(), schoolId, UUID.randomUUID(), classId, "Term 1", "TERM",
            LocalDate.now(), LocalDate.now(), ExamStatus.SCHEDULED);
        student = new Student(UUID.randomUUID(), schoolId, "ADM-1", "Diya", "Sharma", null, Gender.FEMALE,
            null, null, null, "Parent", "9999999999", null, null,
            UUID.randomUUID(), classId, null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
    }

    @Test
    void savesNewReportWithRatingsInOrder() {
        when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        when(studentRepository.findById(student.getId())).thenReturn(Optional.of(student));
        when(reportRepository.findByExamIdAndStudentId(exam.getId(), student.getId())).thenReturn(Optional.empty());
        when(reportRepository.save(any(ExamProgressReport.class))).thenAnswer(inv -> inv.getArgument(0));

        ProgressReportRequest request = request("Diya is a happy, curious learner.",
            rating(" Language and communication ", "Excellent"),
            rating("Fine motor skills", "Developing"));

        ProgressReportResponse response = service.saveReport(exam.getId(), student.getId(), request, teacherId);

        assertThat(response.getOverallRemarks()).isEqualTo("Diya is a happy, curious learner.");
        assertThat(response.getRatings()).extracting(SkillRatingItem::getSkillArea)
            .containsExactly("Language and communication", "Fine motor skills");
        assertThat(response.getEnteredBy()).isEqualTo(teacherId);
        verify(tenantGuard).assertSchoolAccessible(schoolId);
    }

    @Test
    void savingAgainReplacesPreviousRatings() {
        ExamProgressReport existing = new ExamProgressReport(UUID.randomUUID(), exam.getId(), student.getId());
        existing.getRatings().add(new SkillRating("Early numeracy", "Needs support", null, 0));
        when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        when(studentRepository.findById(student.getId())).thenReturn(Optional.of(student));
        when(reportRepository.findByExamIdAndStudentId(exam.getId(), student.getId())).thenReturn(Optional.of(existing));
        when(reportRepository.save(any(ExamProgressReport.class))).thenAnswer(inv -> inv.getArgument(0));

        ProgressReportResponse response = service.saveReport(exam.getId(), student.getId(),
            request(null, rating("Early numeracy", "Good")), teacherId);

        assertThat(response.getReportId()).isEqualTo(existing.getId());
        assertThat(response.getRatings()).hasSize(1);
        assertThat(response.getRatings().get(0).getRating()).isEqualTo("Good");
    }

    @Test
    void rejectsStudentFromAnotherClass() {
        Student other = new Student(UUID.randomUUID(), schoolId, "ADM-2", "Om", "Rao", null, Gender.MALE,
            null, null, null, "Parent", "9999999999", null, null,
            UUID.randomUUID(), UUID.randomUUID(), null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
        when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        when(studentRepository.findById(other.getId())).thenReturn(Optional.of(other));

        assertThatThrownBy(() -> service.saveReport(exam.getId(), other.getId(), request("ok"), teacherId))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("class");
        verify(reportRepository, never()).save(any());
    }

    @Test
    void rejectsDuplicateSkillAreaAndEmptyReport() {
        when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        when(studentRepository.findById(student.getId())).thenReturn(Optional.of(student));

        assertThatThrownBy(() -> service.saveReport(exam.getId(), student.getId(),
            request(null, rating("Creativity", "Good"), rating("creativity", "Excellent")), teacherId))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("twice");

        assertThatThrownBy(() -> service.saveReport(exam.getId(), student.getId(), request("  "), teacherId))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("at least one");
    }

    @Test
    void deniesOtherSchoolsExam() {
        when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        doThrow(new AccessDeniedException("no")).when(tenantGuard).assertSchoolAccessible(schoolId);

        assertThatThrownBy(() -> service.getReportsForExam(exam.getId())).isInstanceOf(AccessDeniedException.class);
        verify(reportRepository, never()).findByExamId(any());
    }

    @Test
    void templateOffersPreschoolSkillAreas() {
        ProgressReportTemplate template = service.getTemplate();
        assertThat(template.getSkillAreas()).contains("Language and communication", "Fine motor skills");
        assertThat(template.getRatingScale()).containsExactly("Excellent", "Good", "Developing", "Needs support");
    }

    private ProgressReportRequest request(String remarks, SkillRatingItem... ratings) {
        ProgressReportRequest request = new ProgressReportRequest();
        request.setOverallRemarks(remarks);
        request.setRatings(List.of(ratings));
        return request;
    }

    private SkillRatingItem rating(String area, String value) {
        SkillRatingItem item = new SkillRatingItem();
        item.setSkillArea(area);
        item.setRating(value);
        return item;
    }
}
