package com.mgps.school;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SchoolProfileRulesTest {

    @Test
    void codeIsNormalisedAndChecked() {
        assertEquals("MGPS-SON", SchoolProfileRules.code("  mgps son "));
        assertEquals("MGPS-SON", SchoolProfileRules.code("mgps__son"));
        assertNull(SchoolProfileRules.code(" "));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.code("AB"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.code("MGPS-"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.code("MGPS/SON"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.code("ABCDEFGHIJKLMNOPQ"));
    }

    @Test
    void suggestedCodeComesFromTheCityAndAvoidsTakenOnes() {
        assertEquals("MGPS-VAR", SchoolProfileRules.suggestCode("Varanasi", "X", c -> false));
        Set<String> taken = Set.of("MGPS-VAR", "MGPS-VAR2");
        assertEquals("MGPS-VAR3", SchoolProfileRules.suggestCode("Varanasi", "X", taken::contains));
        assertEquals("MGPS-MOT", SchoolProfileRules.suggestCode("", "Mother's Goose", c -> false));
        assertEquals("MGPS-SCH", SchoolProfileRules.suggestCode(null, "", c -> false));
    }

    @Test
    void gstinNeedsTheRightShapeAndState() {
        assertEquals("09ABCDE1234F1Z5", SchoolProfileRules.gstin(" 09abcde1234f1z5 "));
        assertNull(SchoolProfileRules.gstin(""));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.gstin("09ABCDE1234F1Y5"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.gstin("99ABCDE1234F1Z5"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.gstin("09ABCDE1234F1Z"));
    }

    @Test
    void phonesEmailsCapacityTimezoneLanguage() {
        assertEquals("9876543210", SchoolProfileRules.phone("+91 98765 43210", "Owner phone"));
        assertEquals("9876543210", SchoolProfileRules.phone("09876543210", "Owner phone"));
        var ex = assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.phone("12345", "Owner phone"));
        assertTrue(ex.getMessage().startsWith("Owner phone"));
        assertEquals("a@b.in", SchoolProfileRules.email(" A@B.in ", "Owner email"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.email("a@b", "Owner email"));
        assertEquals(120, SchoolProfileRules.capacity(120));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.capacity(0));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.capacity(5001));
        assertEquals("Asia/Kolkata", SchoolProfileRules.timezone(null));
        assertEquals("Asia/Dubai", SchoolProfileRules.timezone("Asia/Dubai"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.timezone("Mars/Base"));
        assertEquals("hi", SchoolProfileRules.language("HI"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.language("fr"));
    }

    @Test
    void holdingOrClosingNeedsAReason() {
        assertNull(SchoolProfileRules.statusReason("ACTIVE", "anything"));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.statusReason("SUSPENDED", null));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.statusReason("INACTIVE", "no"));
        assertEquals("Fees unpaid for Q3", SchoolProfileRules.statusReason("SUSPENDED", "  Fees   unpaid for Q3 "));
        assertTrue(SchoolProfileRules.STATUS_MEANING.keySet().containsAll(Set.of("ACTIVE", "SUSPENDED", "INACTIVE")));
    }

    @Test
    void sessionRunsAprilToMarch() {
        LocalDate[] s = SchoolProfileRules.sessionFor(LocalDate.of(2026, 12, 22));
        assertEquals(LocalDate.of(2026, 4, 1), s[0]);
        assertEquals(LocalDate.of(2027, 3, 31), s[1]);
        LocalDate[] early = SchoolProfileRules.sessionFor(LocalDate.of(2027, 2, 1));
        assertEquals(LocalDate.of(2026, 4, 1), early[0]);
        assertEquals("2026-27", SchoolProfileRules.sessionName(s[0], s[1]));
        assertEquals("2027", SchoolProfileRules.sessionName(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31)));
        assertDoesNotThrow(() -> SchoolProfileRules.checkSession(s[0], s[1]));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.checkSession(s[1], s[0]));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.checkSession(s[0], s[0].plusMonths(19)));
        assertThrows(BusinessLogicException.class, () -> SchoolProfileRules.checkSession(null, s[1]));
    }
}
