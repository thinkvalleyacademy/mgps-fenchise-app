package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DiaryRepository extends JpaRepository<DiaryEntry, UUID> {
    Optional<DiaryEntry> findByStudentIdAndDiaryDate(UUID studentId, LocalDate date);
    List<DiaryEntry> findByStudentIdInAndDiaryDate(Collection<UUID> studentIds, LocalDate date);
    List<DiaryEntry> findByStudentIdAndDiaryDateBetweenOrderByDiaryDateDesc(UUID studentId, LocalDate from, LocalDate to);
}
