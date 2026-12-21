package com.mgps.student.repository;

import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentRepository extends JpaRepository<Student, UUID> {
    boolean existsByAdmissionNumber(String admissionNumber);
    Optional<Student> findByAdmissionNumber(String admissionNumber);
    Optional<Student> findBySchoolIdAndAdmissionNumber(UUID schoolId, String admissionNumber);
    Page<Student> findBySchoolId(UUID schoolId, Pageable pageable);
    List<Student> findByClassId(UUID classId);
    List<Student> findBySchoolIdAndClassId(UUID schoolId, UUID classId);

    /** Children sharing any of these guardian phones: as the main parent phone or the second guardian's. */
    @org.springframework.data.jpa.repository.Query(value = "SELECT s.* FROM students s LEFT JOIN student_details d ON d.student_id = s.id "
        + "WHERE s.school_id = :schoolId AND s.id <> :studentId AND (s.parent_phone IN (:phones) OR d.guardian2_phone IN (:phones))",
        nativeQuery = true)
    List<Student> findSiblings(@org.springframework.data.repository.query.Param("schoolId") UUID schoolId,
                               @org.springframework.data.repository.query.Param("studentId") UUID studentId,
                               @org.springframework.data.repository.query.Param("phones") java.util.Collection<String> phones);
    List<Student> findBySchoolIdAndAcademicYearId(UUID schoolId, UUID academicYearId);
    Page<Student> findByStatus(StudentStatus status, Pageable pageable);
    List<Student> findBySchoolIdAndStatusIn(UUID schoolId, java.util.Collection<StudentStatus> statuses);
}
