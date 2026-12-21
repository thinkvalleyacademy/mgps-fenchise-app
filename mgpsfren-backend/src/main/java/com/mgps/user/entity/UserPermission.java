package com.mgps.user.entity;

/**
 * Permissions used by the user management module.
 */
public enum UserPermission {
    USER_VIEW_SELF,
    USER_LIST,
    USER_READ,
    USER_CREATE,
    USER_UPDATE,
    USER_UPDATE_STATUS,
    USER_DELETE,
    USER_BULK_IMPORT,
    USER_MANAGE_PERMISSIONS,
    ACADEMIC_MANAGE,
    STUDENT_MANAGE,
    /** Read students (lists, profiles) without admitting/editing them. */
    STUDENT_VIEW,
    /** See attendance registers and summaries. */
    ATTENDANCE_VIEW,
    /** Take / correct student attendance. Teachers only. */
    ATTENDANCE_MARK,
    /** See uploaded timetables. */
    TIMETABLE_VIEW,
    /** Upload / remove timetables (and use the advanced timetable builder). */
    TIMETABLE_MANAGE,
    STAFF_MANAGE,
    FEE_MANAGE,
    EXAM_MANAGE,
    /** Enter marks and write progress reports for exams in the caller's own classes. */
    EXAM_MARKS,
    COMMUNICATION_MANAGE,
    CURRICULUM_VIEW,
    CURRICULUM_MANAGE,
    AUTH_REFRESH_TOKEN,
    AUTH_LOGOUT,
    PERMISSION_VIEW,
    /** Lists of individual children (dues, low attendance) and revealing a parent's full phone number. */
    PERSONAL_DATA_VIEW
}
