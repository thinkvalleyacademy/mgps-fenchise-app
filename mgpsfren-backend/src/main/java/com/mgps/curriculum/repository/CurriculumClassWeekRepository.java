package com.mgps.curriculum.repository;

import com.mgps.curriculum.entity.CurriculumClassWeek;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CurriculumClassWeekRepository extends JpaRepository<CurriculumClassWeek, UUID> {
    List<CurriculumClassWeek> findByWeekId(UUID weekId);
    List<CurriculumClassWeek> findByWeekIdIn(List<UUID> weekIds);
    Optional<CurriculumClassWeek> findByWeekIdAndClassId(UUID weekId, UUID classId);
}
