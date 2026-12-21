package com.mgps.communication.service;

import com.mgps.common.exception.ResourceNotFoundException;
import com.mgps.communication.dto.CommunicationDtos.NotificationResponse;
import com.mgps.communication.entity.Notification;
import com.mgps.communication.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final List<NotificationChannel> channels;

    public NotificationService(NotificationRepository notificationRepository, List<NotificationChannel> channels) {
        this.notificationRepository = notificationRepository;
        this.channels = channels;
    }

    /** Each user's alert preferences; looked up lazily, and absent in plain unit tests. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<com.mgps.account.AccountService> accounts;

    public void notify(NotificationMessage message) {
        com.mgps.account.AccountService prefs = accounts == null ? null : accounts.getIfAvailable();
        if (prefs != null && prefs.isMuted(message.recipientUserId(), message.category())) {
            log.debug("{} alert to {} skipped: turned off in their preferences", message.category(), message.recipientUserId());
            return;
        }
        for (NotificationChannel channel : channels) {
            try {
                channel.send(message);
            } catch (Exception ex) {
                log.error("Notification channel {} failed to deliver to {}", channel.getClass().getSimpleName(),
                    message.recipientUserId(), ex);
            }
        }
    }

    /** Looked up lazily: notices that were archived, ended or deleted leave the inbox too. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mgps.communication.repository.AnnouncementRepository announcements;

    /**
     * Everything sent to the user: personal messages and their copies of notices (the
     * app shows the notice copies on the board, not in the inbox list, but counts them
     * as unread until opened). Copies of notices no longer on the board are left out.
     */
    public List<NotificationResponse> getInboxForUser(UUID userId) {
        List<Notification> all = notificationRepository.findByRecipientUserIdOrderByCreatedAtDesc(userId);
        java.util.Set<UUID> live = liveAnnouncements(all);
        return all.stream()
            .filter(n -> n.getAnnouncementId() == null || live.contains(n.getAnnouncementId()))
            .map(this::map)
            .collect(Collectors.toList());
    }

    private java.util.Set<UUID> liveAnnouncements(List<Notification> list) {
        java.util.Set<UUID> ids = list.stream().map(Notification::getAnnouncementId).filter(java.util.Objects::nonNull)
            .collect(Collectors.toSet());
        if (ids.isEmpty() || announcements == null) return ids;
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        return announcements.findAllById(ids).stream()
            .filter(a -> a.isPublished() && !a.isArchived() && (a.getExpiresAt() == null || a.getExpiresAt().isAfter(now)))
            .map(com.mgps.communication.entity.Announcement::getId)
            .collect(Collectors.toSet());
    }

    public int markAllRead(UUID userId) {
        return notificationRepository.markAllRead(userId);
    }

    public NotificationResponse markRead(UUID notificationId, UUID userId) {
        Notification notification = notificationRepository.findById(notificationId)
            .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));
        if (!notification.getRecipientUserId().equals(userId)) {
            throw new AccessDeniedException("Not permitted to modify another user's notification");
        }
        notification.setRead(true);
        return map(notificationRepository.save(notification));
    }

    private NotificationResponse map(Notification notification) {
        NotificationResponse response = new NotificationResponse();
        response.setNotificationId(notification.getId());
        response.setTitle(notification.getTitle());
        response.setBody(notification.getBody());
        response.setCategory(notification.getCategory());
        response.setRead(notification.isRead());
        response.setCreatedAt(notification.getCreatedAt());
        response.setLink(notification.getLink());
        return response;
    }
}
