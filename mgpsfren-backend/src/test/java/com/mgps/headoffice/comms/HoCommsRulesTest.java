package com.mgps.headoffice.comms;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.user.entity.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HoCommsRulesTest {

    @Test
    void titlesAndBodiesAreTrimmedAndBounded() {
        assertEquals("Winter break dates", HoCommsRules.title("  Winter   break dates ", "circular"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.title("ab", "circular"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.title("x".repeat(201), "circular"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.body("too short", "circular"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.body(null, "circular"));
        assertEquals("Ten chars!", HoCommsRules.body(" Ten chars! ", "circular"));
    }

    @Test
    void choicesFallBackOrRefuse() {
        assertEquals("CIRCULAR", HoCommsRules.oneOf(null, HoCommsRules.CATEGORIES, "CIRCULAR", "category"));
        assertEquals("URGENT", HoCommsRules.oneOf("urgent", HoCommsRules.CATEGORIES, "CIRCULAR", "category"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.oneOf("SPAM", HoCommsRules.CATEGORIES, "CIRCULAR", "category"));
        assertThrows(BusinessLogicException.class, () -> HoCommsRules.oneOf("", HoCommsRules.AUDIENCES, null, "audience"));
    }

    @Test
    void boardAudienceKeepsAdminCircularsOffTeacherAndParentBoards() {
        assertEquals(UserRole.SCHOOL_ADMIN, HoCommsRules.boardAudience("BRANCH_ADMINS"));
        assertEquals(UserRole.TEACHER, HoCommsRules.boardAudience("TEACHERS"));
        assertEquals(UserRole.PARENT, HoCommsRules.boardAudience("PARENTS"));
        assertNull(HoCommsRules.boardAudience("EVERYONE"));
    }

    @Test
    void adminsAlwaysGetItOthersByAudience() {
        assertTrue(HoCommsRules.addressed("PARENTS", UserRole.SCHOOL_ADMIN, null));
        assertTrue(HoCommsRules.addressed("BRANCH_ADMINS", UserRole.TEACHER, "PRINCIPAL"));
        assertFalse(HoCommsRules.addressed("BRANCH_ADMINS", UserRole.TEACHER, null));
        assertTrue(HoCommsRules.addressed("TEACHERS", UserRole.TEACHER, null));
        assertTrue(HoCommsRules.addressed("TEACHERS", UserRole.STAFF, "TEACHER"));
        assertFalse(HoCommsRules.addressed("TEACHERS", UserRole.PARENT, null));
        assertTrue(HoCommsRules.addressed("PARENTS", UserRole.PARENT, null));
        assertFalse(HoCommsRules.addressed("PARENTS", UserRole.ACCOUNTANT, null));
        assertTrue(HoCommsRules.addressed("EVERYONE", UserRole.ACCOUNTANT, null));
    }

    @Test
    void requestsMoveBetweenSides() {
        assertEquals(HoCommsRules.ANSWERED, HoCommsRules.afterMessage(HoCommsRules.OPEN, true));
        assertEquals(HoCommsRules.OPEN, HoCommsRules.afterMessage(HoCommsRules.ANSWERED, false));
        assertEquals(HoCommsRules.OPEN, HoCommsRules.afterMessage(HoCommsRules.CLOSED, false));
        assertFalse(HoCommsRules.canReply(HoCommsRules.CLOSED, true));
        assertTrue(HoCommsRules.canReply(HoCommsRules.CLOSED, false));
        assertTrue(HoCommsRules.canReply(HoCommsRules.OPEN, true));
    }
}
