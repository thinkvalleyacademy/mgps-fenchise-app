package com.mgps.examination.service;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.examination.dto.ExamDtos.ExamResponse;
import com.mgps.examination.dto.ExamDtos.ExamStatusUpdateRequest;
import com.mgps.examination.entity.Exam;
import com.mgps.examination.entity.ExamMark;
import com.mgps.examination.entity.ExamProgressReport;
import com.mgps.examination.entity.ExamSchedule;
import com.mgps.examination.entity.ExamStatus;
import com.mgps.examination.repository.ExamMarkRepository;
import com.mgps.examination.repository.ExamProgressReportRepository;
import com.mgps.examination.repository.ExamRepository;
import com.mgps.examination.repository.ExamScheduleRepository;
import com.mgps.student.entity.Gender;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import com.mgps.student.repository.StudentRepository;
import com.mgps.tenant.TenantGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The marks / reports counts on an exam, and the rule that an exam completes only with every mark in. */
@ExtendWith(MockitoExtension.class)
class ExamCoverageTest {

    @Mock private ExamRepository examRepository;
    @Mock private ExamScheduleRepository scheduleRepository;
    @Mock private ExamMarkRepository markRepository;
    @Mock private ExamProgressReportRepository reportRepository;
    @Mock private StudentRepository studentRepository;
    @Mock private TenantGuard tenantGuard;

    private ExamService service;
    private final UUID schoolId = UUID.randomUUID();
    private final UUID classId = UUID.randomUUID();
    private Exam exam;
    private List<Student> kids;
    private List<ExamSchedule> papers;
    private final List<ExamMark> marks = new ArrayList<>();

    @BeforeEach
    void setUp() {
        service = new ExamService(examRepository, tenantGuard);
        ReflectionTestUtils.setField(service, "scheduleRepository", scheduleRepository);
        ReflectionTestUtils.setField(service, "markRepository", markRepository);
        ReflectionTestUtils.setField(service, "reportRepository", reportRepository);
        ReflectionTestUtils.setField(service, "studentRepository", studentRepository);

        exam = new Exam(UUID.randomUUID(), schoolId, UUID.randomUUID(), classId, "Unit Test 1", "UNIT",
            LocalDate.now(), LocalDate.now(), ExamStatus.SCHEDULED);
        kids = List.of(kid("A"), kid("B"), kid("C"));
        papers = List.of(paper(), paper());

        lenient().when(examRepository.findById(exam.getId())).thenReturn(Optional.of(exam));
        lenient().when(examRepository.save(any(Exam.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(studentRepository.findBySchoolIdAndClassId(schoolId, classId)).thenReturn(kids);
        lenient().when(scheduleRepository.findByExamId(exam.getId())).thenReturn(papers);
        lenient().when(markRepository.findByExamId(exam.getId())).thenReturn(marks);
        lenient().when(reportRepository.findByExamId(exam.getId()))
            .thenReturn(List.of(new ExamProgressReport(UUID.randomUUID(), exam.getId(), kids.get(0).getId())));
    }

    @Test
    void countsMarksAgainstChildrenInTheClass() {
        mark(0, 0, "18");
        mark(0, 1, null);          // absent counts as dealt with
        mark(1, 0, "15");
        mark(1, 0, "16");          // a duplicate row for the same child and paper counts once
        marks.add(new ExamMark(UUID.randomUUID(), papers.get(0).getId(), exam.getId(), UUID.randomUUID(),
            UUID.randomUUID(), new BigDecimal("10"), false, null, null)); // a child no longer in the class

        ExamResponse r = service.getExam(exam.getId());

        assertThat(r.getStudents()).isEqualTo(3);
        assertThat(r.getPapers()).isEqualTo(2);
        assertThat(r.getMarksExpected()).isEqualTo(6);
        assertThat(r.getMarksEntered()).isEqualTo(3);
        assertThat(r.getReportsWritten()).isEqualTo(1);
    }

    @Test
    void cannotCompleteWithMarksMissing() {
        mark(0, 0, "18");
        ExamStatusUpdateRequest req = new ExamStatusUpdateRequest();
        req.setStatus(ExamStatus.COMPLETED);

        assertThatThrownBy(() -> service.updateStatus(exam.getId(), req))
            .isInstanceOf(BusinessLogicException.class)
            .hasMessageContaining("5 of 6 marks are still to enter");
        verify(examRepository, never()).save(any());
    }

    @Test
    void completesOnceEveryChildHasAMarkInEveryPaper() {
        for (int p = 0; p < 2; p++) for (int k = 0; k < 3; k++) mark(p, k, k == 2 ? null : "12");
        ExamStatusUpdateRequest req = new ExamStatusUpdateRequest();
        req.setStatus(ExamStatus.COMPLETED);

        ExamResponse r = service.updateStatus(exam.getId(), req);

        assertThat(r.getStatus()).isEqualTo(ExamStatus.COMPLETED);
        assertThat(r.getMarksEntered()).isEqualTo(r.getMarksExpected());
    }

    private void mark(int paper, int kid, String value) {
        marks.add(new ExamMark(UUID.randomUUID(), papers.get(paper).getId(), exam.getId(), UUID.randomUUID(),
            kids.get(kid).getId(), value == null ? null : new BigDecimal(value), value == null, null, null));
    }

    private ExamSchedule paper() {
        return new ExamSchedule(UUID.randomUUID(), exam.getId(), UUID.randomUUID(), LocalDate.now(),
            LocalTime.of(9, 0), LocalTime.of(10, 0), null, new BigDecimal("20"), null);
    }

    private Student kid(String name) {
        return new Student(UUID.randomUUID(), schoolId, "ADM-" + name, name, "Kumar", null, Gender.FEMALE,
            null, null, null, "Parent", "9999999999", null, null,
            UUID.randomUUID(), classId, null, LocalDate.now(), null, StudentStatus.ACTIVE, null, null);
    }
}
