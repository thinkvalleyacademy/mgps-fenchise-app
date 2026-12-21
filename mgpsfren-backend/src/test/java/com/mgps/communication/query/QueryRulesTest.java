package com.mgps.communication.query;

import com.mgps.access.AccessScopeService.Scope;
import com.mgps.communication.query.ParentQuery.Status;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class QueryRulesTest {

    private final UUID school = UUID.randomUUID();
    private final UUID nursery = UUID.randomUUID();
    private final UUID lkg = UUID.randomUUID();
    private final UUID parent = UUID.randomUUID();

    private ParentQuery query(UUID classId) {
        return new ParentQuery(school, UUID.randomUUID(), classId, parent, "FEES", "Receipt");
    }

    @Test
    void schoolReplyMovesItAlongAndFlagsTheParent() {
        ParentQuery q = query(nursery);
        assertThat(q.getStatus()).isEqualTo(Status.OPEN);
        assertThat(q.isSchoolUnread()).isTrue();
        q.seenBy(true);
        q.messageFrom(true);
        assertThat(q.getStatus()).isEqualTo(Status.IN_PROGRESS);
        assertThat(q.isParentUnread()).isTrue();
        assertThat(q.isSchoolUnread()).isFalse();
    }

    @Test
    void parentWritingAfterResolvedReopensIt() {
        ParentQuery q = query(nursery);
        q.resolve(UUID.randomUUID());
        assertThat(q.getStatus()).isEqualTo(Status.RESOLVED);
        assertThat(q.getResolvedAt()).isNotNull();
        q.messageFrom(false);
        assertThat(q.getStatus()).isEqualTo(Status.IN_PROGRESS);
        assertThat(q.getResolvedAt()).isNull();
        assertThat(q.isSchoolUnread()).isTrue();
    }

    @Test
    void whoSeesAQuestion() {
        ParentQuery q = query(nursery);
        UUID teacher = UUID.randomUUID();
        Scope admin = new Scope(true, UserRole.SCHOOL_ADMIN, Set.of(UserRole.SCHOOL_ADMIN), Set.of(), Set.of());
        Scope nurseryTeacher = new Scope(false, UserRole.TEACHER, Set.of(UserRole.TEACHER), Set.of(nursery), Set.of());
        Scope lkgTeacher = new Scope(false, UserRole.TEACHER, Set.of(UserRole.TEACHER), Set.of(lkg), Set.of());
        Scope otherParent = new Scope(false, UserRole.PARENT, Set.of(UserRole.PARENT), Set.of(nursery), Set.of(UUID.randomUUID()));
        Scope owner = new Scope(false, UserRole.PARENT, Set.of(UserRole.PARENT), Set.of(nursery), Set.of(q.getStudentId()));

        assertThat(QueryService.canSee(q, admin, UUID.randomUUID())).isTrue();
        assertThat(QueryService.canSee(q, nurseryTeacher, teacher)).isTrue();
        assertThat(QueryService.canSee(q, lkgTeacher, teacher)).isFalse();
        assertThat(QueryService.canSee(q, otherParent, UUID.randomUUID())).as("another parent of the same class").isFalse();
        assertThat(QueryService.canSee(q, owner, parent)).isTrue();

        q.assign(teacher);
        assertThat(QueryService.canSee(q, lkgTeacher, teacher)).as("assigned to them").isTrue();
        assertThat(QueryService.canAssign(nurseryTeacher)).isFalse();
        assertThat(QueryService.canAssign(admin)).isTrue();
    }

    @Test
    void previewIsOneShortLine() {
        String p = QueryService.preview("Line one\n\nline two " + "x".repeat(300));
        assertThat(p).doesNotContain("\n").hasSizeLessThanOrEqualTo(160).endsWith("…");
    }
}
