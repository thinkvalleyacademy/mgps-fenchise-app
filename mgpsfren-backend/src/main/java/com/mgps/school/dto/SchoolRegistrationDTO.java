package com.mgps.school.dto;

import java.util.UUID;

/**
 * DTO for School Registration Request.
 */
public class SchoolRegistrationDTO {

    /** Onboarding details (#43). */
    private SchoolProfile profile;
    public SchoolProfile getProfile() { return profile; }
    public void setProfile(SchoolProfile profile) { this.profile = profile; }

    /** The first session to open in the new branch; defaults to the current April–March session. */
    private java.time.LocalDate sessionStart;
    private java.time.LocalDate sessionEnd;
    public java.time.LocalDate getSessionStart() { return sessionStart; }
    public void setSessionStart(java.time.LocalDate sessionStart) { this.sessionStart = sessionStart; }
    public java.time.LocalDate getSessionEnd() { return sessionEnd; }
    public void setSessionEnd(java.time.LocalDate sessionEnd) { this.sessionEnd = sessionEnd; }

    private String name;
    private String adminEmail;
    private String adminPassword;
    private String adminPhone;
    private String address;
    private String city;
    private String state;
    private String postalCode;
    private String logoUrl;
    private String themeColor;
    private UUID subscriptionPlanId;

    public SchoolRegistrationDTO() {
    }

    public SchoolRegistrationDTO(String name, String adminEmail, String adminPassword, String adminPhone, String address,
                                 String city, String state, String postalCode, String logoUrl, UUID subscriptionPlanId) {
        this.name = name;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.adminPhone = adminPhone;
        this.address = address;
        this.city = city;
        this.state = state;
        this.postalCode = postalCode;
        this.logoUrl = logoUrl;
        this.subscriptionPlanId = subscriptionPlanId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getAdminEmail() {
        return adminEmail;
    }

    public void setAdminEmail(String adminEmail) {
        this.adminEmail = adminEmail;
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
    }

    public String getAdminPhone() {
        return adminPhone;
    }

    public void setAdminPhone(String adminPhone) {
        this.adminPhone = adminPhone;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getPostalCode() {
        return postalCode;
    }

    public void setPostalCode(String postalCode) {
        this.postalCode = postalCode;
    }

    public UUID getSubscriptionPlanId() {
        return subscriptionPlanId;
    }

    public void setSubscriptionPlanId(UUID subscriptionPlanId) {
        this.subscriptionPlanId = subscriptionPlanId;
    }

    public String getLogoUrl() {
        return logoUrl;
    }

    public void setLogoUrl(String logoUrl) {
        this.logoUrl = logoUrl;
    }
    /** Brand colour for the school's portal, as #RRGGBB; null means the default MGPS theme. */
    public String getThemeColor() { return themeColor; }
    public void setThemeColor(String themeColor) { this.themeColor = themeColor; }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String name;
        private String adminEmail;
        private String adminPassword;
        private String adminPhone;
        private String address;
        private String city;
        private String state;
        private String postalCode;
        private String logoUrl;
        private UUID subscriptionPlanId;

        private Builder() {
        }

        public Builder name(String name) {
            this.name = name;
            return this;
        }

        public Builder adminEmail(String adminEmail) {
            this.adminEmail = adminEmail;
            return this;
        }

        public Builder adminPassword(String adminPassword) {
            this.adminPassword = adminPassword;
            return this;
        }

        public Builder adminPhone(String adminPhone) {
            this.adminPhone = adminPhone;
            return this;
        }

        public Builder address(String address) {
            this.address = address;
            return this;
        }

        public Builder city(String city) {
            this.city = city;
            return this;
        }

        public Builder state(String state) {
            this.state = state;
            return this;
        }

        public Builder postalCode(String postalCode) {
            this.postalCode = postalCode;
            return this;
        }

        public Builder logoUrl(String logoUrl) {
            this.logoUrl = logoUrl;
            return this;
        }

        public Builder subscriptionPlanId(UUID subscriptionPlanId) {
            this.subscriptionPlanId = subscriptionPlanId;
            return this;
        }

        public SchoolRegistrationDTO build() {
            return new SchoolRegistrationDTO(name, adminEmail, adminPassword, adminPhone, address, city, state, postalCode, logoUrl, subscriptionPlanId);
        }
    }
}
