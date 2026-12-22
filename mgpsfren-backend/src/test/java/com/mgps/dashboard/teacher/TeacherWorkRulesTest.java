package com.mgps.dashboard.teacher;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class TeacherWorkRulesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test
    void marksAreDueOnceAnExamStarts() {
        assertTrue(TeacherWorkRules.marksDue("COMPLETED", null, null, TODAY));
        assertTrue(TeacherWorkRules.marksDue("SCHEDULED", TODAY, TODAY.plusDays(3), TODAY));
        assertFalse(TeacherWorkRules.marksDue("SCHEDULED", TODAY.plusDays(1), TODAY.plusDays(3), TODAY));
        assertFalse(TeacherWorkRules.marksDue("CANCELLED", TODAY.minusDays(9), TODAY.minusDays(5), TODAY));
        assertFalse(TeacherWorkRules.marksDue("SCHEDULED", null, null, TODAY));
    }

    @Test
    void reportsOnlyForTermAssessments() {
        assertTrue(TeacherWorkRules.reportsDue("TERM", "COMPLETED", null, null, TODAY));
        assertFalse(TeacherWorkRules.reportsDue("UNIT_TEST", "COMPLETED", null, null, TODAY));
    }

    @Test
    void leaveChecks() {
        assertDoesNotThrow(() -> TeacherWorkRules.checkLeave("CASUAL", TODAY.plusDays(2), TODAY.plusDays(3), "Family function", TODAY, false));
        assertDoesNotThrow(() -> TeacherWorkRules.checkLeave("SICK", TODAY.minusDays(7), TODAY.minusDays(6), "Fever", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave(null, TODAY, TODAY, "Fever", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("SICK", TODAY.plusDays(3), TODAY.plusDays(2), "Fever", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("SICK", TODAY.minusDays(8), TODAY, "Fever", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("SICK", TODAY.plusDays(181), TODAY.plusDays(181), "Trip", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("EARNED", TODAY, TODAY.plusDays(30), "Long trip", TODAY, false));
        assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("SICK", TODAY, TODAY, " a ", TODAY, false));
        BusinessLogicException e = assertThrows(BusinessLogicException.class, () -> TeacherWorkRules.checkLeave("SICK", TODAY, TODAY, "Fever", TODAY, true));
        assertTrue(e.getMessage().contains("already"));
        assertEquals(30, TeacherWorkRules.days(TODAY, TODAY.plusDays(29)));
    }
}
