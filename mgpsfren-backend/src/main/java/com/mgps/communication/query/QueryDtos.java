package com.mgps.communication.query;

import com.mgps.communication.dto.CommunicationDtos.Attachment;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class QueryDtos {
    private QueryDtos() {
    }

    public record NewQuery(UUID studentId, String category, String subject, String body, Attachment attachment) {
    }

    public record Reply(String body, Attachment attachment) {
    }

    public record Assign(UUID userId) {
    }

    public record Resolve(String note) {
    }

    public record QueryView(UUID queryId, UUID studentId, String studentName, String className, String parentName,
                            String category, String subject, String status, UUID assignedTo, String assignedToName,
                            boolean unread, int messages, String lastMessage, boolean lastFromSchool,
                            LocalDateTime lastMessageAt, LocalDateTime createdAt, LocalDateTime resolvedAt) {
    }

    public record MessageView(UUID messageId, String authorName, boolean fromSchool, boolean mine, String body,
                              String attachmentName, LocalDateTime createdAt) {
    }

    public record QueryThread(QueryView query, List<MessageView> messages, boolean canAssign, boolean canReply) {
    }

    public record Assignee(UUID userId, String name, String role) {
    }

    public record Counts(int open, int unread) {
    }
}
