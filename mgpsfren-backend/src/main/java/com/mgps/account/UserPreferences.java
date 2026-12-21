package com.mgps.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** A login's own settings. Master table, one row per user, created on first save. */
@Entity
@Table(name = "user_preferences")
public class UserPreferences {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    /** Language for messages and notices from the school: "en" or "hi". */
    @Column(nullable = false, length = 5)
    private String language = "en";

    @Column(name = "attendance_alerts", nullable = false)
    private boolean attendanceAlerts = true;

    @Column(name = "fee_reminders", nullable = false)
    private boolean feeReminders = true;

    @Column(name = "message_alerts", nullable = false)
    private boolean messageAlerts = true;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    protected UserPreferences() {
    }

    public UserPreferences(UUID userId) {
        this.userId = userId;
    }

    public UUID getUserId() { return userId; }
    public String getLanguage() { return language; }
    public boolean isAttendanceAlerts() { return attendanceAlerts; }
    public boolean isFeeReminders() { return feeReminders; }
    public boolean isMessageAlerts() { return messageAlerts; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public void update(String language, Boolean attendanceAlerts, Boolean feeReminders, Boolean messageAlerts) {
        if (language != null) this.language = language;
        if (attendanceAlerts != null) this.attendanceAlerts = attendanceAlerts;
        if (feeReminders != null) this.feeReminders = feeReminders;
        if (messageAlerts != null) this.messageAlerts = messageAlerts;
        this.updatedAt = LocalDateTime.now();
    }
}
