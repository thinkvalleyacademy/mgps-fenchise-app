package com.mgps.curriculum.library;

import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;

import java.util.List;
import java.util.Optional;

/** Curriculum content a school's year can be filled from: the built-in library or a head-office release. */
public interface CurriculumSource {
    List<CalendarWeek> calendarWeeks();

    Optional<TrackWeek> week(CurriculumTrack track, int weekNo);
}
