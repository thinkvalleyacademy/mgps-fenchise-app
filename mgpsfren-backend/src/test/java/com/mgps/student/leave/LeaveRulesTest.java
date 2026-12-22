package com.mgps.student.leave;

import com.mgps.common.exception.BusinessLogicException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LeaveRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 21);

    @Test
    void leaveIsForTodayOrLaterWithinLimits() {
        assertDoesNotThrow(() -> LeaveRules.checkDates(TODAY, TODAY, TODAY));
        assertDoesNotThrow(() -> LeaveRules.checkDates(TODAY.plusDays(5), TODAY.plusDays(34), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkDates(TODAY.minusDays(1), TODAY, TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkDates(TODAY.plusDays(3), TODAY.plusDays(2), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkDates(TODAY, TODAY.plusDays(30), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkDates(TODAY.plusDays(91), TODAY.plusDays(92), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkDates(null, TODAY, TODAY));
    }

    @Test
    void absencesAreExplainedForThePastTwoWeeks() {
        assertDoesNotThrow(() -> LeaveRules.checkExplainDate(TODAY, TODAY));
        assertDoesNotThrow(() -> LeaveRules.checkExplainDate(TODAY.minusDays(14), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkExplainDate(TODAY.minusDays(15), TODAY));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.checkExplainDate(TODAY.plusDays(1), TODAY));
    }

    @Test
    void parentsGiveARealReason() {
        assertEquals("SICK", LeaveRules.reason(" sick "));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.reason("NOT_INFORMED"));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.reason("HOLIDAY"));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.reason(null));
        assertNull(LeaveRules.note("  ", false));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.note(" ", true));
        assertThrows(BusinessLogicException.class, () -> LeaveRules.note("x".repeat(501), false));
    }

    @Test
    void explanationsAreRecordedAndLeaveWaitsForTheTeacher() {
        LeaveRequest leave = request(LeaveRequest.LEAVE, TODAY.plusDays(2), TODAY.plusDays(4));
        LeaveRequest explained = request(LeaveRequest.EXPLANATION, TODAY.minusDays(1), TODAY.minusDays(1));
        assertEquals(LeaveRequest.PENDING, leave.getStatus());
        assertEquals(LeaveRequest.APPROVED, explained.getStatus());
        assertTrue(leave.covers(TODAY.plusDays(3)));
        assertFalse(leave.covers(TODAY.plusDays(5)));
    }

    @Test
    void parentsCancelPendingLeaveOrApprovedLeaveNotYetStarted() {
        LeaveRequest pending = request(LeaveRequest.LEAVE, TODAY, TODAY);
        assertTrue(LeaveService.canCancel(pending, TODAY));

        LeaveRequest future = request(LeaveRequest.LEAVE, TODAY.plusDays(1), TODAY.plusDays(2));
        future.decide(LeaveRequest.APPROVED, UUID.randomUUID(), "Teacher", null, LocalDateTime.now());
        assertTrue(LeaveService.canCancel(future, TODAY));

        LeaveRequest started = request(LeaveRequest.LEAVE, TODAY, TODAY.plusDays(2));
        started.decide(LeaveRequest.APPROVED, UUID.randomUUID(), "Teacher", null, LocalDateTime.now());
        assertFalse(LeaveService.canCancel(started, TODAY));

        assertFalse(LeaveService.canCancel(request(LeaveRequest.EXPLANATION, TODAY, TODAY), TODAY));
    }

    @Test
    void spansReadNaturally() {
        assertEquals("21 Dec", LeaveService.span(TODAY, TODAY));
        assertEquals("21 Dec – 23 Dec", LeaveService.span(TODAY, TODAY.plusDays(2)));
    }

    private static LeaveRequest request(String kind, LocalDate from, LocalDate to) {
        return new LeaveRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Parent", kind,
            from, to, "SICK", null, LocalDateTime.of(2026, 12, 21, 9, 0));
    }
}
