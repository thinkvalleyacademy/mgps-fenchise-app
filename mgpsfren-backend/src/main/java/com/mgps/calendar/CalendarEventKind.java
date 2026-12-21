package com.mgps.calendar;

/** HOLIDAY and BREAK close the school; TERM labels the days it covers; EVENT is a day to note (sports day, PTM). */
public enum CalendarEventKind {
    HOLIDAY,
    BREAK,
    TERM,
    EVENT;

    public boolean closesSchool() {
        return this == HOLIDAY || this == BREAK;
    }
}
