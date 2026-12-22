package com.mgps.access;

import java.util.List;
import java.util.UUID;

public final class AccessDtos {
    private AccessDtos() {
    }

    public record ClassRef(UUID classId, String className) {
    }

    public record ChildRef(UUID studentId, String studentName, String admissionNumber, UUID classId, String className,
                           String relationship) {
    }

    /** What the logged-in user can see; the frontend narrows its menus and dropdowns with it. */
    public record MyAccessResponse(String role, boolean unrestricted, List<ClassRef> classes, List<ChildRef> children) {
    }

    public record TeacherClassesRequest(List<UUID> classIds) {
    }

    public record ParentLinkItem(UUID studentId, String relationship) {
    }

    public record ParentStudentsRequest(List<ParentLinkItem> students) {
    }

    /** Families on the app: enrolled children, how many have a parent login, and how many of those parents have signed in. */
    public record FamilyCoverage(int children, int withParentLogin, int parentSignedIn, int parentActive30Days,
                                 List<ChildRef> withoutParentLogin) {
    }
}
