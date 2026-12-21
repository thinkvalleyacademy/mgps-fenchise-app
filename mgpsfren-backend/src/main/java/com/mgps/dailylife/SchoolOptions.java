package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** Per-school switches. A play school with no houses or departments can hide that screen. */
@Entity
@Table(name = "school_options")
public class SchoolOptions {
    @Id @Column(name = "school_id") private UUID schoolId;
    @Column(name = "show_houses", nullable = false) private boolean showHouses = true;
    @UpdateTimestamp @Column(name = "updated_at") private LocalDateTime updatedAt;

    protected SchoolOptions() {
    }

    public SchoolOptions(UUID schoolId) {
        this.schoolId = schoolId;
    }

    public UUID getSchoolId() { return schoolId; }
    public boolean isShowHouses() { return showHouses; }
    public void setShowHouses(boolean showHouses) { this.showHouses = showHouses; }
}
