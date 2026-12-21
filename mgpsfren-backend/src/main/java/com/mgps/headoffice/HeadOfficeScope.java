package com.mgps.headoffice;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

/** One branch a regional manager may see. Lives in the master database. */
@Entity
@Table(name = "head_office_scopes", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "school_id"}))
public class HeadOfficeScope {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "school_id", nullable = false)
    private UUID schoolId;

    protected HeadOfficeScope() {}

    public HeadOfficeScope(UUID userId, UUID schoolId) {
        this.id = UUID.randomUUID();
        this.userId = userId;
        this.schoolId = schoolId;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getSchoolId() { return schoolId; }
}
