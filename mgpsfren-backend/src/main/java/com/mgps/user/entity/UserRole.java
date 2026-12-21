package com.mgps.user.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * Supported user roles in the MGPS platform.
 */
public enum UserRole {
    SUPER_ADMIN,
    SCHOOL_ADMIN,
    PRINCIPAL,
    TEACHER,
    STUDENT,
    PARENT,
    ACCOUNTANT,
    STAFF,
    /** Head office, read-only: sees every branch's figures, changes nothing. */
    HO_READONLY,
    /** Head office finance: fee collection, dues and plans across branches, read-only. */
    HO_FINANCE,
    /** Regional manager: read-only, and only for the branches assigned to them. */
    HO_REGIONAL;

    /** Head-office staff below the super admin. */
    public static final Set<UserRole> HEAD_OFFICE_STAFF = EnumSet.of(HO_READONLY, HO_FINANCE, HO_REGIONAL);

    /** Works from head office (the master database) rather than inside one school. */
    public boolean isHeadOffice() {
        return this == SUPER_ADMIN || HEAD_OFFICE_STAFF.contains(this);
    }
}
