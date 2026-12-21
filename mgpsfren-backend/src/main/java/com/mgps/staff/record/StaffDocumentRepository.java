package com.mgps.staff.record;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface StaffDocumentRepository extends JpaRepository<StaffDocument, UUID> {
    List<StaffDocument> findByStaffIdOrderByUploadedAtDesc(UUID staffId);
}
