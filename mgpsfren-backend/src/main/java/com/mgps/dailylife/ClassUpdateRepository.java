package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ClassUpdateRepository extends JpaRepository<ClassUpdate, UUID> {
    List<ClassUpdate> findByClassIdAndUpdateDateBetweenOrderByUpdateDateDescCreatedAtDesc(UUID classId, LocalDate from, LocalDate to);
}
