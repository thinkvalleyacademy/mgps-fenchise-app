package com.mgps.student.repository;

import com.mgps.student.entity.StudentDetails;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface StudentDetailsRepository extends JpaRepository<StudentDetails, UUID> {
}
