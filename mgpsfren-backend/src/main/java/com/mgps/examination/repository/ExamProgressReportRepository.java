package com.mgps.examination.repository;

import com.mgps.examination.entity.ExamProgressReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExamProgressReportRepository extends JpaRepository<ExamProgressReport, UUID> {
    Optional<ExamProgressReport> findByExamIdAndStudentId(UUID examId, UUID studentId);
    List<ExamProgressReport> findByExamId(UUID examId);
    List<ExamProgressReport> findByStudentId(UUID studentId);
}
