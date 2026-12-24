package com.mgps.mcp;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.headoffice.HeadOfficeAccess;
import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SchoolToolsTest {

    private static final UUID SON = UUID.randomUUID(), VAR = UUID.randomUUID();
    private final HeadOfficeAccess headOffice = mock(HeadOfficeAccess.class);
    private final SchoolTools tools = new SchoolTools(null, null, null, null, headOffice, null);

    private static AuthenticatedUser user(UserRole role, UUID school) {
        AppUser u = new AppUser();
        u.setId(UUID.randomUUID());
        u.setEmail("x@example.com");
        u.setPasswordHash("x");
        u.setRole(role);
        u.setSchoolId(school);
        u.setStatus(UserStatus.ACTIVE);
        return new AuthenticatedUser(u, List.of());
    }

    private Set<String> visibleTo(AuthenticatedUser u) {
        return tools.all().stream().filter(t -> t.allowedFor(u)).map(SchoolTools.Tool::name).collect(java.util.stream.Collectors.toSet());
    }

    @Test
    void eachRoleSeesOnlyItsTools() {
        assertThat(visibleTo(user(UserRole.SCHOOL_ADMIN, SON)))
            .containsExactlyInAnyOrder("whoami", "closed_days", "attendance_summary", "fee_summary", "admissions_summary");
        assertThat(visibleTo(user(UserRole.ACCOUNTANT, SON))).containsExactlyInAnyOrder("whoami", "closed_days", "fee_summary");
        assertThat(visibleTo(user(UserRole.TEACHER, SON))).containsExactlyInAnyOrder("whoami", "closed_days");
        assertThat(visibleTo(user(UserRole.PARENT, SON))).containsExactlyInAnyOrder("whoami", "closed_days");
        assertThat(visibleTo(user(UserRole.HO_FINANCE, null)))
            .containsExactlyInAnyOrder("whoami", "list_branches", "closed_days", "fee_summary", "franchise_overview");
        assertThat(visibleTo(user(UserRole.SUPER_ADMIN, null))).hasSize(7);
        assertThat(tools.all().get(0).allowedFor(null)).isFalse();
    }

    @Test
    void branchStaffAreAlwaysAnsweredAboutTheirOwnBranch() {
        AuthenticatedUser admin = user(UserRole.SCHOOL_ADMIN, SON);
        assertThat(tools.school(admin, Map.of())).isEqualTo(SON);
        assertThat(tools.school(admin, Map.of("schoolId", SON.toString()))).isEqualTo(SON);
        assertThatThrownBy(() -> tools.school(admin, Map.of("schoolId", VAR.toString()))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void headOfficeMustNameABranchTheyCanSee() {
        AuthenticatedUser regional = user(UserRole.HO_REGIONAL, null);
        when(headOffice.canSee(SON)).thenReturn(true);
        when(headOffice.canSee(VAR)).thenReturn(false);
        assertThatThrownBy(() -> tools.school(regional, Map.of())).isInstanceOf(BusinessLogicException.class).hasMessageContaining("list_branches");
        assertThatThrownBy(() -> tools.school(regional, Map.of("schoolId", "not-a-uuid"))).isInstanceOf(BusinessLogicException.class);
        assertThat(tools.school(regional, Map.of("schoolId", SON.toString()))).isEqualTo(SON);
        assertThatThrownBy(() -> tools.school(regional, Map.of("schoolId", VAR.toString()))).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void datesAndRangesAreCheckedWithPlainMessages() {
        assertThat(SchoolTools.date(Map.of("from", "2026-12-01"), "from", null)).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(SchoolTools.date(Map.of(), "from", LocalDate.of(2026, 1, 1))).isEqualTo(LocalDate.of(2026, 1, 1));
        assertThatThrownBy(() -> SchoolTools.date(Map.of("from", "1 Dec"), "from", null)).hasMessageContaining("YYYY-MM-DD");
        assertThatThrownBy(() -> SchoolTools.range(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 1), 10)).hasMessageContaining("on or before");
        assertThatThrownBy(() -> SchoolTools.range(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 1), 400)).hasMessageContaining("400");
        assertThatThrownBy(() -> SchoolTools.range(null, LocalDate.of(2026, 12, 1), 400)).hasMessageContaining("both");
    }

    @Test
    void schemasAreStrictObjects() {
        tools.all().forEach(t -> {
            assertThat(t.inputSchema()).containsEntry("type", "object").containsEntry("additionalProperties", false);
            assertThat(t.description()).isNotBlank();
        });
        assertThat(SchoolTools.row("a", 1, "b", null)).containsOnlyKeys("a");
    }

    @Test
    @SuppressWarnings("unchecked")
    void outsideAiAppsNeverGetChildrensNames() {
        com.mgps.report.ReportService reports = mock(com.mgps.report.ReportService.class);
        var due = new com.mgps.report.ReportDtos.FeeDueRow(UUID.randomUUID(), "Aarav Sharma", "A1", null, "Nursery", "Parent",
            "9999999999", java.math.BigDecimal.TEN, java.math.BigDecimal.ZERO, null, null, java.math.BigDecimal.TEN, LocalDate.of(2026, 4, 1));
        when(reports.feeReport(SON, null)).thenReturn(new com.mgps.report.ReportDtos.FeeReport(null, "2026-27", null,
            java.math.BigDecimal.TEN, java.math.BigDecimal.ZERO, null, null, java.math.BigDecimal.TEN, 1, List.of(), List.of(due), false));
        SchoolTools withReports = new SchoolTools(reports, null, null, null, headOffice, null);
        SchoolTools.Tool fees = withReports.all().stream().filter(t -> t.name().equals("fee_summary")).findFirst().orElseThrow();
        AuthenticatedUser admin = user(UserRole.SCHOOL_ADMIN, SON);

        var ctx = org.springframework.security.core.context.SecurityContextHolder.getContext();
        try {
            var auth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(admin, null, List.of());
            ctx.setAuthentication(auth);
            Map<String, Object> inApp = (Map<String, Object>) fees.handler().apply(admin, Map.of());
            assertThat(inApp).containsKey("mostStillDue");

            auth.setDetails(new com.mgps.user.security.ExternalApp("mcp_x", UUID.randomUUID().toString()));
            Map<String, Object> outside = (Map<String, Object>) fees.handler().apply(admin, Map.of());
            assertThat(outside).doesNotContainKey("mostStillDue").containsKey("stillDue");
            assertThat(String.valueOf(outside.get("note"))).contains("outside AI apps");
            assertThat(outside.toString()).doesNotContain("Aarav");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }
}
