package com.mgps.curriculum.repository;

import com.mgps.curriculum.entity.CurriculumDayPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CurriculumDayPlanRepository extends JpaRepository<CurriculumDayPlan, UUID> {
    List<CurriculumDayPlan> findByClassWeekIdInOrderByPlanDate(List<UUID> classWeekIds);
    Optional<CurriculumDayPlan> findByClassWeekIdAndDayOfWeek(UUID classWeekId, DayOfWeek dayOfWeek);
    Optional<CurriculumDayPlan> findByClassIdAndPlanDate(UUID classId, LocalDate planDate);
}
