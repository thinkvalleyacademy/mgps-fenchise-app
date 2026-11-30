package com.mgps.curriculum.repository;

import com.mgps.curriculum.entity.CurriculumWeek;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CurriculumWeekRepository extends JpaRepository<CurriculumWeek, UUID> {
    List<CurriculumWeek> findByAcademicYearIdOrderByWeekNo(UUID academicYearId);
    Optional<CurriculumWeek> findByAcademicYearIdAndWeekNo(UUID academicYearId, Integer weekNo);
    List<CurriculumWeek> findByAcademicYearIdAndWeekNoGreaterThanEqualOrderByWeekNo(UUID academicYearId, Integer weekNo);
    Optional<CurriculumWeek> findFirstBySchoolIdAndStartDateLessThanEqualOrderByStartDateDesc(UUID schoolId, LocalDate date);
}
