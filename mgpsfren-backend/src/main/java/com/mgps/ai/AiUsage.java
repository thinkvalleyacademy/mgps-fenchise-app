package com.mgps.ai;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One question to the AI assistant (master database). Counts only: who asked, from which branch,
 * which model, how many tokens and what happened. Never the question or the answer.
 */
@Entity
@Table(name = "ai_usage", indexes = {
    @Index(name = "ix_ai_usage_created", columnList = "created_at"),
    @Index(name = "ix_ai_usage_user_created", columnList = "user_id, created_at")
})
public class AiUsage {

    /** OK answered; BUSY every model busy; TIMEOUT; ERROR; CAPPED refused by a limit before any model call. */
    public enum Status { OK, BUSY, TIMEOUT, ERROR, CAPPED }

    @Id
    public UUID id = UUID.randomUUID();

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "user_id")
    public UUID userId;

    @Column(name = "school_id")
    public UUID schoolId;

    @Column(length = 30)
    public String role;

    @Column(length = 60)
    public String model;

    @Enumerated(EnumType.STRING)
    @Column(length = 12, nullable = false)
    public Status status;

    @Column(name = "model_calls")
    public int modelCalls;

    @Column(name = "tool_calls")
    public int toolCalls;

    @Column(name = "input_tokens")
    public long inputTokens;

    @Column(name = "output_tokens")
    public long outputTokens;

    @Column(name = "thinking_tokens")
    public long thinkingTokens;

    /** Times a busy model (429/503) made the agent move to the next one. */
    @Column(name = "busy_retries")
    public int busyRetries;

    @Column(name = "names_hidden")
    public int namesHidden;

    /** Step 7 guardrails that acted on the answer, e.g. "ungrounded" or "redacted:2". */
    @Column(name = "guard_actions", length = 80)
    public String guardActions;

    @Column(name = "duration_ms")
    public long durationMs;
}
