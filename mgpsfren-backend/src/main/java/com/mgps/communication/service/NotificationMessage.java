package com.mgps.communication.service;

import java.util.UUID;

/**
 * A message to deliver to one recipient, independent of the {@link NotificationChannel}
 * that ends up carrying it. {@code link} is the place in the app to act on it;
 * {@code announcementId} marks a copy of a notice-board notice.
 */
public record NotificationMessage(UUID schoolId, UUID recipientUserId, String title, String body, String category,
                                  String link, UUID announcementId) {

    public NotificationMessage(UUID schoolId, UUID recipientUserId, String title, String body, String category) {
        this(schoolId, recipientUserId, title, body, category, null, null);
    }

    public NotificationMessage(UUID schoolId, UUID recipientUserId, String title, String body, String category, String link) {
        this(schoolId, recipientUserId, title, body, category, link, null);
    }
}
