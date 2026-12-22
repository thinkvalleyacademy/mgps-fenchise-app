package com.mgps.headoffice.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.UUID;

/** One head-office setting (master database): a key and its text value. */
@Entity
@Table(name = "ho_settings")
public class HoSetting {
    @Id
    @Column(name = "setting_key", length = 60)
    public String key;

    @Column(name = "setting_value", length = 2000)
    public String value;

    @Column(name = "updated_at")
    public LocalDateTime updatedAt;

    @Column(name = "updated_by")
    public UUID updatedBy;

    public HoSetting() {
    }

    public HoSetting(String key, String value) {
        this.key = key;
        this.value = value;
    }
}
