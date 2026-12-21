package com.mgps.student.attendance;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.Student;
import com.mgps.student.entity.StudentAttendance;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static com.mgps.student.entity.AttendanceStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class AttendanceRulesTest {

    @Test
    void teachersCanChangeARegisterForThreeDays() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        assertTrue(AttendanceRules.withinWindow(mon, mon));
        assertTrue(AttendanceRules.withinWindow(mon, mon.plusDays(3)));
        assertFalse(AttendanceRules.withinWindow(mon, mon.plusDays(4)));
        assertFalse(AttendanceRules.withinWindow(mon.plusDays(1), mon), "future days are never open");
        assertEquals(LocalDate.of(2026, 12, 17), AttendanceRules.editableUntil(mon));
    }

    @Test
    void lateCountsAsAttendedAndHalfDayAsHalf() {
        assertEquals(100.0, AttendanceRules.percent(List.of(PRESENT, LATE)));
        assertEquals(75.0, AttendanceRules.percent(List.of(PRESENT, HALF_DAY)));
        assertEquals(50.0, AttendanceRules.percent(List.of(PRESENT, ABSENT, LEAVE, LATE)));
        assertEquals(0.0, AttendanceRules.percent(List.of()));
        assertTrue(AttendanceRules.cameToSchool(HALF_DAY));
        assertFalse(AttendanceRules.cameToSchool(LEAVE));
    }

    @Test
    void reasonAndArrivalOnlyWhereTheyApply() {
        AttendanceRules.Mark p = AttendanceRules.normalise(PRESENT, "sick", LocalTime.of(9, 30), "  ");
        assertNull(p.reason());
        assertNull(p.arrivedAt());
        assertNull(p.remarks());
        AttendanceRules.Mark a = AttendanceRules.normalise(ABSENT, "sick", LocalTime.of(9, 30), " fever ");
        assertEquals("SICK", a.reason());
        assertNull(a.arrivedAt());
        assertEquals("fever", a.remarks());
        AttendanceRules.Mark l = AttendanceRules.normalise(LATE, "FAMILY", LocalTime.of(9, 40), null);
        assertNull(l.reason());
        assertEquals(LocalTime.of(9, 40), l.arrivedAt());
        assertEquals("TRAVEL", AttendanceRules.normalise(HALF_DAY, "travel", null, null).reason());
    }

    @Test
    void badInputIsRefused() {
        assertThrows(BusinessLogicException.class, () -> AttendanceRules.normalise(null, null, null, null));
        assertThrows(BusinessLogicException.class, () -> AttendanceRules.normalise(ABSENT, "BORED", null, null));
        assertThrows(BusinessLogicException.class, () -> AttendanceRules.normalise(LATE, null, LocalTime.of(3, 0), null));
        assertThrows(BusinessLogicException.class, () -> AttendanceRules.normalise(ABSENT, null, null, "x".repeat(301)));
    }

    @Test
    void whatsappNumbers() {
        assertEquals("919876543210", AttendanceRules.whatsappNumber("98765 43210"));
        assertEquals("919876543210", AttendanceRules.whatsappNumber("+91-98765-43210"));
        assertEquals("919876543210", AttendanceRules.whatsappNumber("09876543210"));
        assertNull(AttendanceRules.whatsappNumber("12345"));
        assertNull(AttendanceRules.whatsappNumber(null));
    }

    @Test
    void absentRunCountsBackFromTheLatestMark() {
        assertEquals(2, AttendanceService.absentRun(List.of(mark(1, PRESENT), mark(2, ABSENT), mark(3, ABSENT))));
        assertEquals(0, AttendanceService.absentRun(List.of(mark(1, ABSENT), mark(2, LATE))));
        assertEquals(0, AttendanceService.absentRun(List.of()));
    }

    @Test
    void parentMessageNamesTheChildAndDay() {
        Student s = new Student();
        s.setFirstName("Aarav");
        s.setParentName("Rajesh Sharma");
        String absent = AttendanceService.message(s, mark(21, ABSENT), LocalDate.of(2026, 12, 21));
        assertTrue(absent.startsWith("Namaste Rajesh Sharma,"), absent);
        assertTrue(absent.contains("Aarav is absent from school today (Mon 21 Dec)"), absent);
        StudentAttendance late = mark(21, LATE);
        late.setArrivedAt(LocalTime.of(9, 25));
        assertTrue(AttendanceService.message(s, late, LocalDate.of(2026, 12, 21)).contains("late today (Mon 21 Dec) at 9:25 AM"));
    }

    private static StudentAttendance mark(int day, AttendanceStatus st) {
        return new StudentAttendance(UUID.randomUUID(), UUID.randomUUID(), LocalDate.of(2026, 12, day), st, null, null, null);
    }
}
