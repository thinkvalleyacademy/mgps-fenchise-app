package com.mgps.headoffice.branch;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class SupportRulesTest {
    @Test
    void reasonAndDurationAreRequired() {
        assertEquals("Parent complaint about fees ticket 42", SupportRules.check("  Parent complaint   about fees ticket 42 ", 30));
        assertThrows(BusinessLogicException.class, () -> SupportRules.check("checking", 30));
        assertThrows(BusinessLogicException.class, () -> SupportRules.check(null, 30));
        assertThrows(BusinessLogicException.class, () -> SupportRules.check("x".repeat(501), 30));
        assertThrows(BusinessLogicException.class, () -> SupportRules.check("Parent complaint about fees", 240));
        assertThrows(BusinessLogicException.class, () -> SupportRules.check("Parent complaint about fees", null));
    }

    @Test
    void onlyReadsAreAllowed() {
        assertTrue(SupportRules.isRead("GET"));
        assertTrue(SupportRules.isRead("options"));
        assertFalse(SupportRules.isRead("POST"));
        assertFalse(SupportRules.isRead("DELETE"));
        assertFalse(SupportRules.isRead(null));
    }

    @Test
    void sessionEndsWhenEndedOrExpired() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 22, 10, 0);
        assertTrue(SupportRules.active(null, now.plusMinutes(1), now));
        assertFalse(SupportRules.active(null, now, now));
        assertFalse(SupportRules.active(now.minusMinutes(1), now.plusMinutes(10), now));
    }
}
