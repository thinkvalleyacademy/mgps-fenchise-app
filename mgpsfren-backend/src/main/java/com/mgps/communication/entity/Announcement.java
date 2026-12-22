package com.mgps.communication.entity;

import com.mgps.user.entity.UserRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "announcements")
public class Announcement {

    @Id
    private UUID id;

    @Column(name = "school_id", nullable = false)
    private UUID schoolId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    /** Null means visible to every role in the school. */
    @Enumerated(EnumType.STRING)
    @Column(name = "audience_role", length = 30)
    private UserRole audienceRole;

    @Column(name = "class_id")
    private UUID classId;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    /** Optional Hindi version, shown to people who chose Hindi in My Account. */
    @Column(name = "title_hi", length = 255)
    private String titleHi;

    @Column(name = "body_hi", columnDefinition = "TEXT")
    private String bodyHi;

    @Column(nullable = false)
    private boolean pinned = false;

    /** Taken off the board by its author or the school; kept for the record. */
    @Column(nullable = false)
    private boolean archived = false;

    /** When it goes out; null means at posting. Until then {@code published} is false and nobody is notified. */
    @Column(name = "publish_at")
    private LocalDateTime publishAt;

    @Column(nullable = false)
    private boolean published = true;

    /** A stored /files/ reference in the private message-files category. */
    @Column(name = "attachment_ref", length = 255)
    private String attachmentRef;

    @Column(name = "attachment_name", length = 255)
    private String attachmentName;

    /** Set when the notice came from a head-office circular (#41): the branch can't change it. */
    @Column(name = "ho_circular_id")
    private UUID hoCircularId;

    @Column(name = "edited_at")
    private LocalDateTime editedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Announcement() {
    }

    public Announcement(UUID id, UUID schoolId, String title, String body, UserRole audienceRole, UUID classId,
                        UUID createdBy, LocalDateTime expiresAt) {
        this.id = id;
        this.schoolId = schoolId;
        this.title = title;
        this.body = body;
        this.audienceRole = audienceRole;
        this.classId = classId;
        this.createdBy = createdBy;
        this.expiresAt = expiresAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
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
    public String getAttachmentRef() { return attachmentRef; }
    public void setAttachmentRef(String attachmentRef) { this.attachmentRef = attachmentRef; }
    public String getAttachmentName() { return attachmentName; }
    public void setAttachmentName(String attachmentName) { this.attachmentName = attachmentName; }
    public LocalDateTime getEditedAt() { return editedAt; }
    public void setEditedAt(LocalDateTime editedAt) { this.editedAt = editedAt; }
    /** Hindi when asked for and written, English otherwise. */
    public String titleFor(String language) { return "hi".equals(language) && hasText(titleHi) ? titleHi : title; }
    public String bodyFor(String language) { return "hi".equals(language) && hasText(bodyHi) ? bodyHi : body; }
    private static boolean hasText(String s) { return s != null && !s.isBlank(); }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public UUID getHoCircularId() { return hoCircularId; }
    public void setHoCircularId(UUID hoCircularId) { this.hoCircularId = hoCircularId; }
}
