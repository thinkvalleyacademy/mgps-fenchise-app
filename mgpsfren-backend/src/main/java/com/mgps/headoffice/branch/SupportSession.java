package com.mgps.headoffice.branch;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** One read-only support view of a branch by head office: who, why, for how long, and what it did (#40). */
@Entity
@Table(name = "support_sessions")
public class SupportSession {
    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "school_name", length = 200) private String schoolName;
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(name = "user_email", nullable = false, length = 150) private String userEmail;
    @Column(name = "user_name", length = 150) private String userName;
    @Column(nullable = false, length = 500) private String reason;
    @Column(nullable = false) private int minutes;
    @Column(name = "started_at", nullable = false) private LocalDateTime startedAt;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;
    @Column(name = "ended_at") private LocalDateTime endedAt;
    @Column(name = "end_reason", length = 20) private String endReason;
    @Column(nullable = false) private int requests;
    @Column(name = "blocked_writes", nullable = false) private int blockedWrites;
    @Column(name = "last_seen_at") private LocalDateTime lastSeenAt;
    @Column(name = "last_path", length = 200) private String lastPath;
    @Column(length = 64) private String ip;
    @Column(name = "user_agent", length = 200) private String userAgent;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getSchoolName() { return schoolName; }
    public void setSchoolName(String schoolName) { this.schoolName = schoolName; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public int getMinutes() { return minutes; }
    public void setMinutes(int minutes) { this.minutes = minutes; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }
    public LocalDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDateTime expiresAt) { this.expiresAt = expiresAt; }
    public LocalDateTime getEndedAt() { return endedAt; }
    public void setEndedAt(LocalDateTime endedAt) { this.endedAt = endedAt; }
    public String getEndReason() { return endReason; }
    public void setEndReason(String endReason) { this.endReason = endReason; }
    public int getRequests() { return requests; }
    public void setRequests(int requests) { this.requests = requests; }
    public int getBlockedWrites() { return blockedWrites; }
    public void setBlockedWrites(int blockedWrites) { this.blockedWrites = blockedWrites; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public String getLastPath() { return lastPath; }
    public void setLastPath(String lastPath) { this.lastPath = lastPath; }
    public String getIp() { return ip; }
    public void setIp(String ip) { this.ip = ip; }
    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }
}
