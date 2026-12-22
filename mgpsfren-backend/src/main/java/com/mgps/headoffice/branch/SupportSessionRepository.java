package com.mgps.headoffice.branch;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SupportSessionRepository extends JpaRepository<SupportSession, UUID> {
    List<SupportSession> findTop20BySchoolIdOrderByStartedAtDesc(UUID schoolId);
    List<SupportSession> findByUserIdAndEndedAtIsNull(UUID userId);
}
