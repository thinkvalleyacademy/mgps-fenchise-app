package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface PickupLogRepository extends JpaRepository<PickupLog, UUID> {
    List<PickupLog> findBySchoolIdAndPickupDateOrderByPickedAtDesc(UUID schoolId, LocalDate date);
    List<PickupLog> findByStudentIdAndPickupDateOrderByPickedAtDesc(UUID studentId, LocalDate date);
}
