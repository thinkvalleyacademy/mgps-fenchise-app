package com.mgps.user.entity;

import com.mgps.common.crypto.EncryptedStringConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Application user entity for authentication and RBAC.
 */
@Entity
@Table(name = "app_users")
public class AppUser implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "school_id")
    private UUID schoolId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(columnDefinition = "TEXT")
    private String phone;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private UserRole role;

    /**
     * Extra roles on top of {@link #role}, e.g. a SCHOOL_ADMIN who also teaches.
     * Stored as a comma-separated list; permissions are the union of all roles.
     */
    @Column(name = "additional_roles", columnDefinition = "TEXT")
    private String additionalRoles;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private UserStatus status = UserStatus.ACTIVE;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @Transient
    private boolean isNew = true;

    public AppUser() {
    }

    public AppUser(UUID id, UUID schoolId, String firstName, String lastName, String email, String phone,
                   String passwordHash, UserRole role, UserStatus status, LocalDateTime lastLoginAt,
                   LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.schoolId = schoolId;
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.role = role;
        this.status = status != null ? status : UserStatus.ACTIVE;
        this.lastLoginAt = lastLoginAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    @Override
    public boolean isNew() { return isNew; }
    public UUID getSchoolId() { return schoolId; }
    public void setSchoolId(UUID schoolId) { this.schoolId = schoolId; }
    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public UserRole getRole() { return role; }
    public void setRole(UserRole role) { this.role = role; }

    public java.util.Set<UserRole> getAdditionalRoles() {
        java.util.Set<UserRole> roles = java.util.EnumSet.noneOf(UserRole.class);
        if (additionalRoles != null) {
            for (String part : additionalRoles.split(",")) {
                String name = part.trim();
                if (!name.isEmpty()) {
                    try {
                        roles.add(UserRole.valueOf(name));
                    } catch (IllegalArgumentException ignored) {
                        // unknown/removed role name: ignore rather than lock the user out
                    }
                }
            }
        }
        if (role != null) {
            roles.remove(role);
        }
        return roles;
    }

    public void setAdditionalRoles(java.util.Collection<UserRole> roles) {
        if (roles == null || roles.isEmpty()) {
            this.additionalRoles = null;
            return;
        }
        this.additionalRoles = roles.stream()
            .filter(r -> r != null && r != role)
            .distinct()
            .sorted()
            .map(Enum::name)
            .collect(java.util.stream.Collectors.joining(","));
        if (this.additionalRoles.isEmpty()) {
            this.additionalRoles = null;
        }
    }

    /** Primary role plus additional roles. */
    public java.util.Set<UserRole> getRoles() {
        java.util.Set<UserRole> roles = java.util.EnumSet.noneOf(UserRole.class);
        if (role != null) {
            roles.add(role);
        }
        roles.addAll(getAdditionalRoles());
        return roles;
    }

    public boolean hasRole(UserRole candidate) {
        return candidate != null && getRoles().contains(candidate);
    }
    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public String getDisplayName() {
        return firstName + " " + lastName;
    }

    @PostLoad
    @PostPersist
    private void markNotNew() {
        this.isNew = false;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UUID id;
        private UUID schoolId;
        private String firstName;
        private String lastName;
        private String email;
        private String phone;
        private String passwordHash;
        private UserRole role;
        private UserStatus status = UserStatus.ACTIVE;
        private LocalDateTime lastLoginAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        private Builder() {
        }

        public Builder id(UUID id) { this.id = id; return this; }
        public Builder schoolId(UUID schoolId) { this.schoolId = schoolId; return this; }
        public Builder firstName(String firstName) { this.firstName = firstName; return this; }
        public Builder lastName(String lastName) { this.lastName = lastName; return this; }
        public Builder email(String email) { this.email = email; return this; }
        public Builder phone(String phone) { this.phone = phone; return this; }
        public Builder passwordHash(String passwordHash) { this.passwordHash = passwordHash; return this; }
        public Builder role(UserRole role) { this.role = role; return this; }
        public Builder status(UserStatus status) { this.status = status; return this; }
        public Builder lastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; return this; }
        public Builder createdAt(LocalDateTime createdAt) { this.createdAt = createdAt; return this; }
        public Builder updatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; return this; }

        public AppUser build() {
            return new AppUser(id, schoolId, firstName, lastName, email, phone, passwordHash, role, status,
                lastLoginAt, createdAt, updatedAt);
        }
    }
}
