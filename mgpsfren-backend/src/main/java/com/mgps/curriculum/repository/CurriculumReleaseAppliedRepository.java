package com.mgps.curriculum.repository;

import com.mgps.curriculum.entity.CurriculumReleaseApplied;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CurriculumReleaseAppliedRepository extends JpaRepository<CurriculumReleaseApplied, UUID> {
    Optional<CurriculumReleaseApplied> findFirstByAcademicYearIdOrderByAppliedAtDesc(UUID academicYearId);
}
