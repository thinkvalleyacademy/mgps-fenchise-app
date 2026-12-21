package com.mgps.calendar;

/** HOLIDAY and BREAK close the school; TERM only labels the days it covers. */
public enum CalendarEventKind {
    HOLIDAY,
    BREAK,
    TERM;

    public boolean closesSchool() {
        return this != TERM;
    }
}
