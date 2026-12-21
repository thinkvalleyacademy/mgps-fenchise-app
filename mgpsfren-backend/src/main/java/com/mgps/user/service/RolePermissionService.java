package com.mgps.user.service;

import com.mgps.user.entity.UserPermission;
import com.mgps.user.entity.UserRole;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.mgps.user.entity.UserPermission.*;

/**
 * Central role-to-permission mapping.
 *
 * <p>A user may hold several roles (primary role + additional roles, e.g. a
 * school admin who also teaches); their permissions are the union.
 *
 * <pre>
 *                     students  attendance  fees  exams  timetable  users  academics
 *   SCHOOL_ADMIN      manage    view        yes   yes    upload     yes    yes
 *   PRINCIPAL         manage    view        yes   yes    upload     read   yes
 *   TEACHER           view      view+MARK   -     yes    view       -      -
 *   ACCOUNTANT        view      -           yes   -      -          read   -
 *   STAFF             -         -           -     -      view       -      -
 *   PARENT / STUDENT  own child (portal)    -     -      view       -      -
 * </pre>
 * Only teachers take attendance (ATTENDANCE_MARK); everyone else who sees
 * attendance sees it read-only.
 */
@Service
public class RolePermissionService {

    private static final Set<UserPermission> BASE = EnumSet.of(USER_VIEW_SELF, AUTH_REFRESH_TOKEN, AUTH_LOGOUT);

    private final EnumMap<UserRole, Set<UserPermission>> permissionMap = new EnumMap<>(UserRole.class);

    public RolePermissionService() {
        // Platform operator: everything except taking class attendance.
        Set<UserPermission> superAdmin = EnumSet.allOf(UserPermission.class);
        superAdmin.remove(ATTENDANCE_MARK);
        // Head office works with totals; individual children's data stays with the school.
        superAdmin.remove(PERSONAL_DATA_VIEW);
        permissionMap.put(UserRole.SUPER_ADMIN, superAdmin);

        permissionMap.put(UserRole.SCHOOL_ADMIN, with(
            USER_LIST, USER_READ, USER_CREATE, USER_UPDATE, USER_UPDATE_STATUS, USER_DELETE, USER_BULK_IMPORT,
            ACADEMIC_MANAGE, STUDENT_MANAGE, STUDENT_VIEW, STAFF_MANAGE, FEE_MANAGE, EXAM_MANAGE, EXAM_MARKS,
            COMMUNICATION_MANAGE, CURRICULUM_VIEW, CURRICULUM_MANAGE,
            ATTENDANCE_VIEW, TIMETABLE_VIEW, TIMETABLE_MANAGE, PERMISSION_VIEW, PERSONAL_DATA_VIEW));

        permissionMap.put(UserRole.PRINCIPAL, with(
            USER_LIST, USER_READ, USER_BULK_IMPORT,
            ACADEMIC_MANAGE, STUDENT_MANAGE, STUDENT_VIEW, STAFF_MANAGE, FEE_MANAGE, EXAM_MANAGE, EXAM_MARKS,
            COMMUNICATION_MANAGE, CURRICULUM_VIEW, CURRICULUM_MANAGE,
            ATTENDANCE_VIEW, TIMETABLE_VIEW, TIMETABLE_MANAGE, PERMISSION_VIEW, PERSONAL_DATA_VIEW));

        permissionMap.put(UserRole.TEACHER, with(
            STUDENT_VIEW, ATTENDANCE_VIEW, ATTENDANCE_MARK, EXAM_MARKS, COMMUNICATION_MANAGE,
            CURRICULUM_VIEW, CURRICULUM_MANAGE, TIMETABLE_VIEW, PERMISSION_VIEW));

        permissionMap.put(UserRole.ACCOUNTANT, with(
            USER_LIST, USER_READ, STUDENT_VIEW, FEE_MANAGE, PERMISSION_VIEW, PERSONAL_DATA_VIEW));

        permissionMap.put(UserRole.STAFF, with(CURRICULUM_VIEW, TIMETABLE_VIEW));

        permissionMap.put(UserRole.PARENT, with(CURRICULUM_VIEW, TIMETABLE_VIEW));

        permissionMap.put(UserRole.STUDENT, with(TIMETABLE_VIEW));

        // Head office below the super admin: read-only. What each may read is decided per
        // endpoint by role (see ReportController, SchoolController, AuditLogController);
        // none holds a *_MANAGE permission, so no change anywhere is possible.
        permissionMap.put(UserRole.HO_READONLY, with(PERMISSION_VIEW));
        permissionMap.put(UserRole.HO_FINANCE, with(PERMISSION_VIEW));
        permissionMap.put(UserRole.HO_REGIONAL, with(PERMISSION_VIEW));
    }

    private static Set<UserPermission> with(UserPermission... extra) {
        Set<UserPermission> set = EnumSet.copyOf(BASE);
        Collections.addAll(set, extra);
        return set;
    }

    public Set<UserPermission> getPermissionsForRole(UserRole role) {
        if (role == null) {
            return Collections.emptySet();
        }
        return Collections.unmodifiableSet(permissionMap.getOrDefault(role, Collections.emptySet()));
    }

    /** Union of the permissions of every given role. */
    public Set<UserPermission> getPermissionsForRoles(Collection<UserRole> roles) {
        Set<UserPermission> all = EnumSet.noneOf(UserPermission.class);
        if (roles != null) {
            roles.forEach(r -> all.addAll(getPermissionsForRole(r)));
        }
        return Collections.unmodifiableSet(all);
    }

    public List<String> getPermissionNamesForRole(UserRole role) {
        return getPermissionsForRole(role).stream().map(Enum::name).sorted().collect(Collectors.toList());
    }

    public Set<String> getAuthorityNamesForRole(UserRole role) {
        return getPermissionsForRole(role).stream()
            .map(Enum::name)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public Set<String> getAuthorityNamesForRoles(Collection<UserRole> roles) {
        return getPermissionsForRoles(roles).stream()
            .map(Enum::name)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
