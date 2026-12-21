package com.mgps.student.attendance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AttendanceChangeRepository extends JpaRepository<AttendanceChange, UUID> {
    List<AttendanceChange> findByStudentIdAndAttendanceDateBetweenOrderByChangedAtDesc(UUID studentId, LocalDate from, LocalDate to);

    List<AttendanceChange> findByStudentIdInAndAttendanceDate(Collection<UUID> studentIds, LocalDate day);
}
