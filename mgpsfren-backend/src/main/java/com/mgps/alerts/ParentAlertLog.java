package com.mgps.alerts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** One automatic parent notice that has been sent; the key makes re-runs idempotent. */
@Entity
@Table(name = "parent_alert_log")
public class ParentAlertLog {

    @Id
    @Column(name = "alert_key", length = 200)
    private String alertKey;

    @Column(name = "school_id", nullable = false)
    private UUID schoolId;

    @Column(name = "recipients", nullable = false)
    private int recipients;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    protected ParentAlertLog() {
    }

    public ParentAlertLog(String alertKey, UUID schoolId, int recipients) {
        this.alertKey = alertKey;
        this.schoolId = schoolId;
        this.recipients = recipients;
        this.sentAt = LocalDateTime.now();
    }

    public String getAlertKey() { return alertKey; }
    public UUID getSchoolId() { return schoolId; }
    public int getRecipients() { return recipients; }
    public LocalDateTime getSentAt() { return sentAt; }
}
