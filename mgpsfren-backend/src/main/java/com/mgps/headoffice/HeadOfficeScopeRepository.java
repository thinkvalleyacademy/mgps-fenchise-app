package com.mgps.headoffice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface HeadOfficeScopeRepository extends JpaRepository<HeadOfficeScope, UUID> {
    List<HeadOfficeScope> findByUserId(UUID userId);
    void deleteByUserId(UUID userId);
}
