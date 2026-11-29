package com.mgps.curriculum.repository;

import com.mgps.curriculum.entity.CurriculumPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CurriculumPeriodRepository extends JpaRepository<CurriculumPeriod, UUID> {
    List<CurriculumPeriod> findByDayPlanIdInOrderByPeriodNo(List<UUID> dayPlanIds);
    List<CurriculumPeriod> findByDayPlanIdOrderByPeriodNo(UUID dayPlanId);
    Optional<CurriculumPeriod> findByDayPlanIdAndPeriodNo(UUID dayPlanId, Integer periodNo);
    void deleteByDayPlanId(UUID dayPlanId);
}
