package com.mgps.student.entity;

/**
 * A child's mark for one school day. LATE and HALF_DAY count as attended
 * (half day as half); ABSENT and LEAVE are away (leave was asked for, absence was not).
 */
public enum AttendanceStatus {
    PRESENT,
    ABSENT,
    LEAVE,
    LATE,
    HALF_DAY
}
