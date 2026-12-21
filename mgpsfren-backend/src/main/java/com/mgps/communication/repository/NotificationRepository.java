package com.mgps.communication.repository;

import com.mgps.communication.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    List<Notification> findByRecipientUserIdOrderByCreatedAtDesc(UUID recipientUserId);

    List<Notification> findByAnnouncementId(UUID announcementId);

    List<Notification> findByRecipientUserIdAndAnnouncementIdIn(UUID recipientUserId, Collection<UUID> announcementIds);

    /** Per notice: [announcementId, recipients, read]. */
    @Query("select n.announcementId, count(n), sum(case when n.read = true then 1 else 0 end) from Notification n "
        + "where n.announcementId in :ids group by n.announcementId")
    List<Object[]> readCounts(@Param("ids") Collection<UUID> ids);

    @Modifying
    @Query("update Notification n set n.read = true where n.recipientUserId = :userId and n.read = false")
    int markAllRead(@Param("userId") UUID userId);

    @Modifying
    @Query("update Notification n set n.read = true where n.recipientUserId = :userId and n.announcementId = :announcementId and n.read = false")
    int markAnnouncementRead(@Param("userId") UUID userId, @Param("announcementId") UUID announcementId);

    @Modifying
    @Query("delete from Notification n where n.announcementId = :announcementId")
    int deleteByAnnouncement(@Param("announcementId") UUID announcementId);
}
