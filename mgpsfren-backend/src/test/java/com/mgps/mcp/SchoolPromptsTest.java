package com.mgps.mcp;

import com.mgps.user.entity.AppUser;
import com.mgps.user.entity.UserRole;
import com.mgps.user.entity.UserStatus;
import com.mgps.user.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SchoolPromptsTest {

    private final SchoolPrompts prompts = new SchoolPrompts();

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

    private Set<String> names(AuthenticatedUser u) {
        return prompts.allowedFor(u).stream().map(SchoolPrompts.Prompt::name).collect(Collectors.toSet());
    }

    @Test
    void eachRoleGetsThePromptsForItsScreens() {
        UUID son = UUID.randomUUID();
        assertEquals(Set.of("attendance_review", "fee_followup", "holiday_notice", "how_do_i"), names(user(UserRole.SCHOOL_ADMIN, son)));
        assertEquals(Set.of("holiday_notice", "how_do_i"), names(user(UserRole.TEACHER, son)));
        assertEquals(Set.of("fee_followup", "how_do_i"), names(user(UserRole.ACCOUNTANT, son)));
        assertEquals(Set.of("attendance_review", "fee_followup", "branch_comparison", "how_do_i"), names(user(UserRole.SUPER_ADMIN, null)));
        assertFalse(prompts.find("fee_followup").orElseThrow().allowedFor(user(UserRole.PARENT, son)));
    }

    @Test
    void argumentsFillInAndBlanksFallBack() {
        var review = prompts.find("attendance_review").orElseThrow();
        assertTrue(review.render(Map.of("month", "October 2026")).startsWith("Review attendance for October 2026."));
        assertFalse(review.render(Map.of("month", " ")).contains("for  "), "a blank month uses last month");
        assertEquals("How do I record a UPI payment in the app?", prompts.find("how_do_i").orElseThrow().render(Map.of("task", "record a UPI payment")));
    }

    @Test
    void promptsNeverAskForNamesAndStayShortEnoughForTheAskBox() {
        for (var p : prompts.all()) {
            String text = p.render(Map.of());
            assertTrue(text.length() < 500, p.name());
            assertFalse(text.contains("[Child"), p.name());
        }
        assertTrue(prompts.find("fee_followup").orElseThrow().render(Map.of()).contains("without naming any child"));
    }

    @Test
    void headOfficeWithoutABranchGetsTheTypedException() {
        SchoolTools.BranchNeeded e = new SchoolTools.BranchNeeded();
        assertTrue(e.getMessage().contains("list_branches"));
        assertTrue(e instanceof com.mgps.common.exception.BusinessLogicException, "clients without elicitation still get the plain message");
    }
}
