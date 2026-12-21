package com.mgps.student.contacts;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContactChangeRepository extends JpaRepository<ContactChangeRequest, UUID> {
    List<ContactChangeRequest> findByStatusOrderByCreatedAtAsc(ContactChangeRequest.Status status);
    List<ContactChangeRequest> findTop20ByOrderByCreatedAtDesc();
    Optional<ContactChangeRequest> findFirstByStudentIdOrderByCreatedAtDesc(UUID studentId);
    List<ContactChangeRequest> findByStudentIdAndStatus(UUID studentId, ContactChangeRequest.Status status);
    long countByStatus(ContactChangeRequest.Status status);
}
