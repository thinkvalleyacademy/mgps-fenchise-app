package com.mgps.curriculum.library;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.DayOfWeek;
import java.util.List;

/**
 * Shape of the built-in curriculum JSON under {@code classpath:curriculum/mgps/}.
 * calendar.json lists every teaching week; tracks/{TRACK}/week-NN.json holds a week's day plans.
 */
public final class LibraryModels {
    private LibraryModels() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Calendar(List<CalendarWeek> weeks) {
    }

    /**
     * @param phase          Aadharshila phase: INITIATION, EXPLORATION or REINFORCEMENT
     * @param gapWeeksBefore non-teaching weeks (summer, Diwali, winter break) between the previous week and this one
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CalendarWeek(int weekNo, String month, String phase, String theme, String title, int gapWeeksBefore) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TrackWeek(int weekNo, String title, String learningOutcome, List<String> assessmentChecklist,
                            String trackNote, List<LibraryDay> days) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LibraryDay(DayOfWeek day, String title, String homeConnection, List<LibraryPeriod> periods) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LibraryPeriod(int periodNo, String subject, String learningDomain, String topic, String objective,
                                String materials, List<String> steps, String assessment, Integer durationMinutes) {
    }
}
