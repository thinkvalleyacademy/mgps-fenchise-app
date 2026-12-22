package com.mgps.timetable.builder;

import com.mgps.common.exception.BusinessLogicException;
import com.mgps.timetable.builder.TimetableRules.Booking;
import com.mgps.timetable.builder.TimetableRules.SlotInput;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TimetableRulesTest {
    private static SlotInput s(String label, int h1, int m1, int h2, int m2) {
        return new SlotInput(null, label, LocalTime.of(h1, m1), LocalTime.of(h2, m2), "PERIOD");
    }

    @Test
    void slotsAreOrderedAndChecked() {
        var out = TimetableRules.checkSlots(List.of(s("P2", 9, 30, 10, 0), s(" P1 ", 9, 0, 9, 30)));
        assertEquals("P1", out.get(0).label());
        assertEquals(1, out.get(0).position());
        assertEquals(2, out.get(1).position());
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of()));
        var ex = assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of(s("P1", 9, 0, 9, 40), s("P2", 9, 30, 10, 0))));
        assertTrue(ex.getMessage().contains("overlaps"));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of(s("P1", 9, 0, 9, 0))));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of(s("P1", 5, 0, 6, 30))));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of(s("P1", 9, 0, 9, 30), s("p1", 10, 0, 10, 30))));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSlots(List.of(s("", 9, 0, 9, 30))));
        var day = TimetableRules.checkSlots(TimetableRules.playSchoolDay());
        assertEquals(8, day.size());
        assertEquals(2, day.stream().filter(x -> x.kind().equals("BREAK")).count());
    }

    @Test
    void daysAndText() {
        assertEquals(List.of(1, 2, 6), TimetableRules.days(List.of(6, 1, 2, 2)));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.days(List.of()));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.days(List.of(0)));
        assertEquals(TimetableRules.DEFAULT_DAYS, TimetableRules.parseDays(null));
        assertEquals(List.of(1, 3, 5), TimetableRules.parseDays("5,1,3"));
        assertEquals("Phonics", TimetableRules.activity("  Phonics "));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.activity(" "));
        assertNull(TimetableRules.room(" "));
        assertEquals("Saturday", TimetableRules.dayName(6));
    }

    @Test
    void teachersAndRoomsCannotBeInTwoPlaces() {
        UUID lkgA = UUID.randomUUID(), lkgB = UUID.randomUUID(), sunita = UUID.randomUUID(), pooja = UUID.randomUUID();
        List<Booking> at = List.of(new Booking(lkgB, "LKG B", sunita, "Sunita", "Art room"));
        assertTrue(TimetableRules.clash(lkgA, sunita, null, at).contains("Sunita already teaches LKG B"));
        assertTrue(TimetableRules.clash(lkgA, pooja, "art room", at).contains("Art room is already used"));
        assertNull(TimetableRules.clash(lkgA, pooja, "Room 2", at));
        assertNull(TimetableRules.clash(lkgB, sunita, "Art room", at), "re-saving the same cell is not a clash");
        assertNull(TimetableRules.clash(lkgA, null, null, at));
    }

    @Test
    void substitutionDates() {
        LocalDate today = LocalDate.of(2026, 12, 22); // Tuesday
        List<Integer> days = List.of(1, 2, 3, 4, 5, 6);
        assertDoesNotThrow(() -> TimetableRules.checkSubstitutionDate(LocalDate.of(2026, 12, 23), 3, days, today));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSubstitutionDate(LocalDate.of(2026, 12, 23), 2, days, today));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSubstitutionDate(LocalDate.of(2026, 12, 27), 7, days, today));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSubstitutionDate(today.minusDays(8), today.minusDays(8).getDayOfWeek().getValue(), List.of(1, 2, 3, 4, 5, 6, 7), today));
        assertThrows(BusinessLogicException.class, () -> TimetableRules.checkSubstitutionDate(today.plusDays(61), today.plusDays(61).getDayOfWeek().getValue(), List.of(1, 2, 3, 4, 5, 6, 7), today));
    }

    @org.junit.jupiter.api.Test
    void sectionLabelDoesNotRepeatTheClass() {
        org.junit.jupiter.api.Assertions.assertEquals("LKG A", TimetableRules.sectionLabel("LKG", "A"));
        org.junit.jupiter.api.Assertions.assertEquals("LKG A", TimetableRules.sectionLabel("LKG", "LKG A"));
        org.junit.jupiter.api.Assertions.assertEquals("Nursery", TimetableRules.sectionLabel("Nursery", " "));
    }
}
