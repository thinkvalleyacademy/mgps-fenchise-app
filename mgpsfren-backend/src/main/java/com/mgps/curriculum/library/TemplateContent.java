package com.mgps.curriculum.library;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A whole curriculum as one document: the teaching calendar plus every track's weeks.
 * Head office edits a draft of this and publishes numbered, read-only releases of it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TemplateContent(List<CalendarWeek> calendar, Map<CurriculumTrack, List<TrackWeek>> tracks)
    implements CurriculumSource {

    @Override
    @JsonIgnore
    public List<CalendarWeek> calendarWeeks() {
        return calendar;
    }

    @Override
    public Optional<TrackWeek> week(CurriculumTrack track, int weekNo) {
        List<TrackWeek> weeks = tracks == null ? null : tracks.get(track);
        if (weeks == null) {
            return Optional.empty();
        }
        return weeks.stream().filter(w -> w.weekNo() == weekNo).findFirst();
    }
}
