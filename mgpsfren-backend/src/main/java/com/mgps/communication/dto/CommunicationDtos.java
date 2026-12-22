package com.mgps.communication.dto;

import com.mgps.user.entity.UserRole;

import java.time.LocalDateTime;
import java.util.UUID;

public final class CommunicationDtos {
    private CommunicationDtos() {
    }

    public static class AnnouncementRequest {
        private UUID schoolId;
        private String title;
        private String body;
        private UserRole audienceRole;
        private UUID classId;
        private LocalDateTime expiresAt;
        private String titleHi;
        private String bodyHi;
        private Boolean pinned;
        /** Send later; null or past means now. */
        private LocalDateTime publishAt;
        private Attachment attachment;
        /** On edit: drop the current attachment. */
        private Boolean removeAttachment;

        public String getTitleHi() { return titleHi; }
        public void setTitleHi(String titleHi) { this.titleHi = titleHi; }
        public String getBodyHi() { return bodyHi; }
        public void setBodyHi(String bodyHi) { this.bodyHi = bodyHi; }
        public Boolean getPinned() { return pinned; }
        public void setPinned(Boolean pinned) { this.pinned = pinned; }
        public LocalDateTime getPublishAt() { return publishAt; }
        public void setPublishAt(LocalDateTime publishAt) { this.publishAt = publishAt; }
        public Attachment getAttachment() { return attachment; }
        public void setAttachment(Attachment attachment) { this.attachment = attachment; }
        public Boolean getRemoveAttachment() { return removeAttachment; }
        public void setRemoveAttachment(Boolean removeAttachment) { this.removeAttachment = removeAttachment; }

        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
        public UserRole getAudienceRole() { return audienceRole; }
        public void setAudienceRole(UserRole audienceRole) { this.audienceRole = audienceRole; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
        public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    }

    public static class AnnouncementResponse {
        private UUID announcementId;
        private UUID schoolId;
        private String title;
        private String body;
        private UserRole audienceRole;
        private UUID classId;
        private UUID createdBy;
        private LocalDateTime expiresAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
        private String titleHi;
        private String bodyHi;
        private boolean pinned;
        private boolean archived;
        private LocalDateTime publishAt;
        private boolean published;
        private String attachmentName;
        private LocalDateTime editedAt;
        private String createdByName;
        /** The caller's own copy: null when they were not sent one (e.g. its author). */
        private Boolean read;
        /** Only for its author and school-wide staff. */
        private Integer recipients;
        private Integer readCount;
        private boolean canManage;
        /** Sent by head office (#41). */
        private boolean fromHeadOffice;

        public String getTitleHi() { return titleHi; }
        public void setTitleHi(String titleHi) { this.titleHi = titleHi; }
        public String getBodyHi() { return bodyHi; }
        public void setBodyHi(String bodyHi) { this.bodyHi = bodyHi; }
        public boolean isPinned() { return pinned; }
        public void setPinned(boolean pinned) { this.pinned = pinned; }
        public boolean isArchived() { return archived; }
        public void setArchived(boolean archived) { this.archived = archived; }
        public LocalDateTime getPublishAt() { return publishAt; }
        public void setPublishAt(LocalDateTime publishAt) { this.publishAt = publishAt; }
        public boolean isPublished() { return published; }
        public void setPublished(boolean published) { this.published = published; }
        public String getAttachmentName() { return attachmentName; }
        public void setAttachmentName(String attachmentName) { this.attachmentName = attachmentName; }
        public LocalDateTime getEditedAt() { return editedAt; }
        public void setEditedAt(LocalDateTime editedAt) { this.editedAt = editedAt; }
        public String getCreatedByName() { return createdByName; }
        public void setCreatedByName(String createdByName) { this.createdByName = createdByName; }
        public Boolean getRead() { return read; }
        public void setRead(Boolean read) { this.read = read; }
        public Integer getRecipients() { return recipients; }
        public void setRecipients(Integer recipients) { this.recipients = recipients; }
        public Integer getReadCount() { return readCount; }
        public void setReadCount(Integer readCount) { this.readCount = readCount; }
        public boolean isCanManage() { return canManage; }
        public void setCanManage(boolean canManage) { this.canManage = canManage; }
        public boolean isFromHeadOffice() { return fromHeadOffice; }
        public void setFromHeadOffice(boolean fromHeadOffice) { this.fromHeadOffice = fromHeadOffice; }

        public UUID getAnnouncementId() { return announcementId; }
        public void setAnnouncementId(UUID announcementId) { this.announcementId = announcementId; }
        public UUID getSchoolId() { return schoolId; }
        public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
        public UserRole getAudienceRole() { return audienceRole; }
        public void setAudienceRole(UserRole audienceRole) { this.audienceRole = audienceRole; }
        public UUID getClassId() { return classId; }
        public void setClassId(UUID classId) { this.classId = classId; }
        public UUID getCreatedBy() { return createdBy; }
        public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
        public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public LocalDateTime getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    }

    public static class NotificationResponse {
        private UUID notificationId;
        private String title;
        private String body;
        private String category;
        private boolean read;
        private LocalDateTime createdAt;
        private String link;

        public String getLink() { return link; }
        public void setLink(String link) { this.link = link; }
        public UUID getNotificationId() { return notificationId; }
        public void setNotificationId(UUID notificationId) { this.notificationId = notificationId; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getBody() { return body; }
        public void setBody(String body) { this.body = body; }
        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }
        public boolean isRead() { return read; }
        public void setRead(boolean read) { this.read = read; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    }

    /** A file sent with a notice or a question: an image or PDF as a data URL. */
    public record Attachment(String name, String dataUrl) {
    }

    /** Who a notice reached and whether they have opened it. */
    public record Reader(UUID userId, String name, String role, boolean read) {
    }

    public record StatusChange(Boolean pinned, Boolean archived) {
    }

    public record TemplateRequest(UUID schoolId, String name, String title, String body, String titleHi, String bodyHi) {
    }

    public record TemplateView(UUID templateId, String name, String title, String body, String titleHi, String bodyHi,
                               LocalDateTime updatedAt) {
    }
}
