package com.mgps.branchaccess;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

/** A branch admin or principal who also runs another branch (#63). Their own branch is app_users.school_id. */
@Entity
@Table(name = "branch_grants", uniqueConstraints = @UniqueConstraint(name = "uq_branch_grants", columnNames = {"user_id", "school_id"}),
    indexes = @Index(name = "ix_branch_grants_user", columnList = "user_id"))
public class BranchGrant {
    @Id public UUID id;
    @Column(name = "user_id", nullable = false) public UUID userId;
    @Column(name = "school_id", nullable = false) public UUID schoolId;
    @Column(name = "granted_by") public UUID grantedBy;
    @Column(name = "granted_at", nullable = false) public LocalDateTime grantedAt;
}
