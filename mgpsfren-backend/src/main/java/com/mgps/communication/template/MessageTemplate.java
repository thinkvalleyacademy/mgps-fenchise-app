package com.mgps.communication.template;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** A notice the school sends often (holiday, PTM, fee reminder…), saved for reuse, in English and optionally Hindi. */
@Entity
@Table(name = "message_templates")
public class MessageTemplate {
    @Id
    private UUID id;
    @Column(name = "school_id", nullable = false)
    private UUID schoolId;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 255)
    private String title;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;
    @Column(name = "title_hi", length = 255)
    private String titleHi;
    @Column(name = "body_hi", columnDefinition = "TEXT")
    private String bodyHi;
    @Column(name = "created_by")
    private UUID createdBy;
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    protected MessageTemplate() {
    }

    public MessageTemplate(UUID schoolId, UUID createdBy) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.createdBy = createdBy;
    }

    public void update(String name, String title, String body, String titleHi, String bodyHi) {
        this.name = name;
        this.title = title;
        this.body = body;
        this.titleHi = titleHi;
        this.bodyHi = bodyHi;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public String getName() { return name; }
    public String getTitle() { return title; }
    public String getBody() { return body; }
    public String getTitleHi() { return titleHi; }
    public String getBodyHi() { return bodyHi; }
    public LocalDateTime getUpdatedAt() { return updatedAt != null ? updatedAt : createdAt; }
}
