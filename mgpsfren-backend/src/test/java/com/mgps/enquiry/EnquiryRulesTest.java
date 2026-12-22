package com.mgps.enquiry;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class EnquiryRulesTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 12, 20, 10, 0);

    @Test
    void onlyRealClassesAreKept() {
        assertEquals("LKG", EnquiryRules.className(" lkg "));
        assertEquals("Playgroup", EnquiryRules.className("PLAYGROUP"));
        assertNull(EnquiryRules.className("Franchise"));
        assertNull(EnquiryRules.className(""));
    }

    @Test
    void mobilesMatchOnTenDigits() {
        assertEquals("9876543210", EnquiryRules.mobileDigits("+91 98765-43210"));
        assertEquals("9876543210", EnquiryRules.mobileDigits("09876543210"));
        assertNull(EnquiryRules.mobileDigits("12345"));
        assertNull(EnquiryRules.mobileDigits("5876543210"));
        assertNull(EnquiryRules.mobileDigits(null));
    }

    @Test
    void sourcesAndStagesAreChecked() {
        assertEquals("WEBSITE", EnquiryRules.source(null));
        assertEquals("WALK_IN", EnquiryRules.source("walk-in"));
        assertThrows(BusinessLogicException.class, () -> EnquiryRules.source("Billboard"));
        assertEquals("VISITED", EnquiryRules.checkStage(" visited "));
        assertThrows(BusinessLogicException.class, () -> EnquiryRules.checkStage("WON"));
        assertTrue(EnquiryRules.isOpen(null));
        assertFalse(EnquiryRules.isOpen("ADMITTED"));
        assertFalse(EnquiryRules.isOpen("CLOSED"));
    }

    @Test
    void aNewEnquiryShouldBeAnsweredWithinADay() {
        assertFalse(EnquiryRules.firstResponseOverdue("NEW", T0, null, T0.plusHours(23)));
        assertTrue(EnquiryRules.firstResponseOverdue("NEW", T0, null, T0.plusHours(25)));
        assertFalse(EnquiryRules.firstResponseOverdue("NEW", T0, T0.plusHours(3), T0.plusDays(5)));
        assertTrue(EnquiryRules.firstResponseOverdue("CONTACTED", T0, T0.plusHours(30), T0.plusDays(5)));
        assertEquals(3.5, EnquiryRules.responseHours(T0, T0.plusMinutes(210)));
        assertNull(EnquiryRules.responseHours(T0, null));
    }

    @Test
    void followUpsAreDueOnTheDayAndAfter() {
        LocalDate today = LocalDate.of(2026, 12, 22);
        assertTrue(EnquiryRules.followUpDue("CONTACTED", today, today));
        assertTrue(EnquiryRules.followUpDue("CONTACTED", today.minusDays(2), today));
        assertFalse(EnquiryRules.followUpDue("CONTACTED", today.plusDays(1), today));
        assertFalse(EnquiryRules.followUpDue("CLOSED", today, today));
        assertEquals(2, EnquiryRules.ageDays(T0, today));
    }

    @Test
    void leavingNewIsTheFirstContact() {
        assertTrue(EnquiryRules.countsAsContact(null, "CONTACTED"));
        assertTrue(EnquiryRules.countsAsContact("NEW", "CLOSED"));
        assertFalse(EnquiryRules.countsAsContact("CONTACTED", "VISITED"));
        assertEquals(2.0, EnquiryRules.median(Arrays.asList(1.0, null, 3.0)));
        assertEquals(2.0, EnquiryRules.median(Arrays.asList(5.0, 1.0, 2.0)));
        assertNull(EnquiryRules.median(Arrays.asList((Double) null)));
    }
}
