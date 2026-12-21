package com.mgps.communication.repository;

import com.mgps.communication.entity.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {
    List<Announcement> findBySchoolIdOrderByCreatedAtDesc(UUID schoolId);

    /** Scheduled notices whose time has come. */
    List<Announcement> findByPublishedFalseAndPublishAtLessThanEqual(LocalDateTime now);
}
