package com.mgps.access;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TeacherClassAssignmentRepository extends JpaRepository<TeacherClassAssignment, UUID> {
    List<TeacherClassAssignment> findByTeacherUserId(UUID teacherUserId);
    List<TeacherClassAssignment> findByClassId(UUID classId);
    void deleteByTeacherUserId(UUID teacherUserId);
}
