package com.mgps.student.leave;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, UUID> {
    List<LeaveRequest> findByStudentIdOrderByFromDateDesc(UUID studentId);

    List<LeaveRequest> findBySchoolIdAndStatusOrderByFromDateAsc(UUID schoolId, String status);

    List<LeaveRequest> findTop100BySchoolIdAndKindAndStatusNotOrderByDecidedAtDesc(UUID schoolId, String kind, String status);

    long countBySchoolIdAndStatusAndClassIdIn(UUID schoolId, String status, Collection<UUID> classIds);

    long countBySchoolIdAndStatus(UUID schoolId, String status);

    /** Open requests (pending or approved) of these children that touch the day. */
    @Query("select r from LeaveRequest r where r.studentId in :ids and r.status in ('PENDING','APPROVED') and r.kind = 'LEAVE' "
        + "and r.fromDate <= :day and r.toDate >= :day")
    List<LeaveRequest> openOn(@Param("ids") Collection<UUID> studentIds, @Param("day") LocalDate day);

    @Query("select r from LeaveRequest r where r.studentId = :id and r.status in ('PENDING','APPROVED') and r.kind = 'LEAVE' "
        + "and r.fromDate <= :to and r.toDate >= :from")
    List<LeaveRequest> overlapping(@Param("id") UUID studentId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
