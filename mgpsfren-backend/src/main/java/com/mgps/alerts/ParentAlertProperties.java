package com.mgps.alerts;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Automatic parent notices. Defaults suit an Indian preschool day: absence notices
 * go out at 11:00 IST, after morning attendance is done.
 *
 * <pre>
 * alerts:
 *   absence-enabled: true
 *   fees-enabled: true
 *   due-soon-days: 3            # heads-up this many days before a fee's due date
 *   reminder-interval-days: 7   # at most one "fees pending" reminder per child per interval
 * </pre>
 * The schedule itself is {@code alerts.cron} / {@code alerts.zone} on {@link ParentAlertScheduler}.
 */
@ConfigurationProperties(prefix = "alerts")
public record ParentAlertProperties(Boolean absenceEnabled, Boolean feesEnabled, Integer dueSoonDays,
                                    Integer reminderIntervalDays) {

    public boolean absence() { return absenceEnabled == null || absenceEnabled; }
    public boolean fees() { return feesEnabled == null || feesEnabled; }
    public int dueSoon() { return dueSoonDays == null ? 3 : Math.max(0, dueSoonDays); }
    public int reminderInterval() { return reminderIntervalDays == null ? 7 : Math.max(1, reminderIntervalDays); }
}
