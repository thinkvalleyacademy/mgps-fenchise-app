package com.mgps.communication.query;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** One message in a parent's question thread, from the parent or from the school. */
@Entity
@Table(name = "query_messages")
public class QueryMessage {
    @Id
    private UUID id;
    @Column(name = "query_id", nullable = false)
    private UUID queryId;
    @Column(name = "author_user_id")
    private UUID authorUserId;
    /** Kept as written, so the thread still reads right if the account is renamed or removed. */
    @Column(name = "author_name", length = 160)
    private String authorName;
    @Column(name = "from_school", nullable = false)
    private boolean fromSchool;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;
    @Column(name = "attachment_ref", length = 255)
    private String attachmentRef;
    @Column(name = "attachment_name", length = 255)
    private String attachmentName;
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected QueryMessage() {
    }

    public QueryMessage(UUID queryId, UUID authorUserId, String authorName, boolean fromSchool, String body) {
        this.id = UUID.randomUUID();
        this.queryId = queryId;
        this.authorUserId = authorUserId;
        this.authorName = authorName;
        this.fromSchool = fromSchool;
        this.body = body;
    }

    void attach(String ref, String name) {
        this.attachmentRef = ref;
        this.attachmentName = name;
    }

    public UUID getId() { return id; }
    public UUID getQueryId() { return queryId; }
    public UUID getAuthorUserId() { return authorUserId; }
    public String getAuthorName() { return authorName; }
    public boolean isFromSchool() { return fromSchool; }
    public String getBody() { return body; }
    public String getAttachmentRef() { return attachmentRef; }
    public String getAttachmentName() { return attachmentName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
