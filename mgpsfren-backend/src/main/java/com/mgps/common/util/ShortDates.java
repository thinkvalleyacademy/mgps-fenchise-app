package com.mgps.common.util;

import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Short month names as the app shows them in the browser (Indian English): "Sept", not "Sep".
 * Every date the server writes into text a parent or the office reads uses these, so a fee
 * schedule, a receipt and a notice all spell the month the same way.
 */
public final class ShortDates {
    private ShortDates() {}

    private static final Map<Long, String> MONTHS = new HashMap<>();
    static {
        String[] names = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sept", "Oct", "Nov", "Dec"};
        for (int i = 0; i < 12; i++) MONTHS.put((long) i + 1, names[i]);
    }

    /** "5 Sept 2026" */
    public static final DateTimeFormatter DAY = new DateTimeFormatterBuilder()
        .appendValue(ChronoField.DAY_OF_MONTH).appendLiteral(' ')
        .appendText(ChronoField.MONTH_OF_YEAR, MONTHS).appendLiteral(' ')
        .appendValue(ChronoField.YEAR, 4).toFormatter(Locale.ENGLISH);

    /** "Sept 2026" */
    public static final DateTimeFormatter MONTH_YEAR = new DateTimeFormatterBuilder()
        .appendText(ChronoField.MONTH_OF_YEAR, MONTHS).appendLiteral(' ')
        .appendValue(ChronoField.YEAR, 4).toFormatter(Locale.ENGLISH);

    /** "Sept" */
    public static final DateTimeFormatter MONTH = new DateTimeFormatterBuilder()
        .appendText(ChronoField.MONTH_OF_YEAR, MONTHS).toFormatter(Locale.ENGLISH);
}
