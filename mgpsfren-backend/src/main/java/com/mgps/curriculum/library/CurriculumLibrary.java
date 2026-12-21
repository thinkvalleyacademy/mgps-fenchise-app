package com.mgps.curriculum.library;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.library.LibraryModels.Calendar;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The Mother Goose curriculum shipped inside the application jar. Read once at startup;
 * schools copy it into their own database through {@code CurriculumService#loadLibrary}.
 */
@Component
public class CurriculumLibrary implements CurriculumSource {

    private static final Logger log = LoggerFactory.getLogger(CurriculumLibrary.class);
    static final String BASE = "classpath:curriculum/mgps/";

    private final Calendar calendar;
    private final Map<CurriculumTrack, Map<Integer, TrackWeek>> weeksByTrack = new EnumMap<>(CurriculumTrack.class);

    public CurriculumLibrary() {
        this(new PathMatchingResourcePatternResolver());
    }

    CurriculumLibrary(PathMatchingResourcePatternResolver resolver) {
        ObjectMapper mapper = new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        try {
            this.calendar = read(mapper, resolver.getResource(BASE + "calendar.json"), Calendar.class);
            for (CurriculumTrack track : CurriculumTrack.values()) {
                Map<Integer, TrackWeek> weeks = new TreeMap<>();
                for (Resource resource : resolver.getResources(BASE + "tracks/" + track.name() + "/week-*.json")) {
                    TrackWeek week = read(mapper, resource, TrackWeek.class);
                    if (weeks.put(week.weekNo(), week) != null) {
                        throw new IllegalStateException("Duplicate curriculum week " + week.weekNo() + " for " + track);
                    }
                }
                weeksByTrack.put(track, Collections.unmodifiableMap(weeks));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the built-in curriculum library", e);
        }
        log.info("Curriculum library loaded: {} calendar weeks, content weeks {}", calendar.weeks().size(),
            weeksByTrack.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().size()).toList());
    }

    private static <T> T read(ObjectMapper mapper, Resource resource, Class<T> type) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            return mapper.readValue(in, type);
        }
    }

    @Override
    public List<CalendarWeek> calendarWeeks() {
        return calendar.weeks();
    }

    @Override
    public Optional<TrackWeek> week(CurriculumTrack track, int weekNo) {
        return Optional.ofNullable(weeksByTrack.get(track).get(weekNo));
    }

    /** The built-in curriculum as one editable document (head office's starting draft). */
    public TemplateContent toContent() {
        Map<CurriculumTrack, List<TrackWeek>> tracks = new EnumMap<>(CurriculumTrack.class);
        weeksByTrack.forEach((track, weeks) -> tracks.put(track, List.copyOf(weeks.values())));
        return new TemplateContent(calendar.weeks(), tracks);
    }

    /** Week numbers that have written day-by-day content, per track. */
    public Map<CurriculumTrack, List<Integer>> availableWeeks() {
        Map<CurriculumTrack, List<Integer>> result = new EnumMap<>(CurriculumTrack.class);
        weeksByTrack.forEach((track, weeks) -> result.put(track, List.copyOf(weeks.keySet())));
        return result;
    }
}
