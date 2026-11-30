package com.mgps.curriculum.library;

import com.mgps.curriculum.entity.CurriculumTrack;
import com.mgps.curriculum.library.LibraryModels.CalendarWeek;
import com.mgps.curriculum.library.LibraryModels.TrackWeek;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Validates the built-in curriculum JSON so a broken content file fails the build, not a school's load. */
class CurriculumLibraryTest {

    private final CurriculumLibrary library = new CurriculumLibrary();

    @Test
    void calendarHas38ConsecutiveTeachingWeeks() {
        List<CalendarWeek> weeks = library.calendarWeeks();
        assertThat(weeks).hasSize(38);
        assertThat(weeks).extracting(CalendarWeek::weekNo)
            .containsExactlyElementsOf(IntStream.rangeClosed(1, 38).boxed().toList());
        assertThat(weeks).allSatisfy(w -> {
            assertThat(w.theme()).isNotBlank();
            assertThat(w.month()).isNotBlank();
            assertThat(w.gapWeeksBefore()).isBetween(0, 10);
            assertThat(w.phase()).isIn("INITIATION", "EXPLORATION", "REINFORCEMENT");
        });
    }

    @Test
    void everyTrackHasWeekOne() {
        Map<CurriculumTrack, List<Integer>> available = library.availableWeeks();
        for (CurriculumTrack track : CurriculumTrack.values()) {
            assertThat(available.get(track)).contains(1);
        }
    }

    @Test
    void everyContentWeekIsComplete() {
        library.availableWeeks().forEach((track, weekNos) -> weekNos.forEach(weekNo -> {
            TrackWeek week = library.week(track, weekNo).orElseThrow();
            String where = track + " week " + weekNo;
            assertThat(weekNo).as(where).isBetween(1, 38);
            assertThat(week.learningOutcome()).as(where).isNotBlank();
            assertThat(week.assessmentChecklist()).as(where).isNotEmpty()
                .allSatisfy(item -> assertThat(item).containsPattern("\\(CG-(1[0-3]|[1-9])\\)$"));
            assertThat(week.days()).as(where).extracting(LibraryModels.LibraryDay::day)
                .containsExactly(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY);
            week.days().forEach(day -> {
                assertThat(day.title()).as(where + " " + day.day()).isNotBlank();
                assertThat(day.periods()).as(where + " " + day.day()).isNotEmpty();
                assertThat(day.periods()).extracting(LibraryModels.LibraryPeriod::periodNo).doesNotHaveDuplicates();
                day.periods().forEach(p -> {
                    String at = where + " " + day.day() + " P" + p.periodNo();
                    assertThat(p.subject()).as(at).isNotBlank();
                    assertThat(p.topic()).as(at).isNotBlank();
                    assertThat(p.objective()).as(at).isNotBlank();
                    assertThat(p.steps()).as(at).isNotEmpty();
                    assertThat(p.assessment()).as(at).isNotBlank();
                    assertThat(p.learningDomain()).as(at).containsPattern("CG-(1[0-3]|[1-9])$");
                });
            });
        }));
    }
}
