package com.mgps.user.twofactor;

import com.mgps.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** A login's authenticator-app secret and backup codes. Master database only. */
@Entity
@Table(name = "user_two_factor")
public class TwoFactorRecord {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(columnDefinition = "TEXT")
    private String secret;

    /** Set during setup until the first code proves the app has it. */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "pending_secret", columnDefinition = "TEXT")
    private String pendingSecret;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "last_used_step", nullable = false)
    private long lastUsedStep;

    /** SHA-256 hashes of unused backup codes, comma separated. */
    @Column(name = "backup_codes", columnDefinition = "TEXT")
    private String backupCodes;

    @Column(name = "enabled_at")
    private LocalDateTime enabledAt;

    protected TwoFactorRecord() {}

    public TwoFactorRecord(UUID userId) { this.userId = userId; }

    public UUID getUserId() { return userId; }
    public String getSecret() { return secret; }
    public void setSecret(String secret) { this.secret = secret; }
    public String getPendingSecret() { return pendingSecret; }
    public void setPendingSecret(String pendingSecret) { this.pendingSecret = pendingSecret; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public long getLastUsedStep() { return lastUsedStep; }
    public void setLastUsedStep(long lastUsedStep) { this.lastUsedStep = lastUsedStep; }
    public String getBackupCodes() { return backupCodes; }
    public void setBackupCodes(String backupCodes) { this.backupCodes = backupCodes; }
    public LocalDateTime getEnabledAt() { return enabledAt; }
    public void setEnabledAt(LocalDateTime enabledAt) { this.enabledAt = enabledAt; }
}
