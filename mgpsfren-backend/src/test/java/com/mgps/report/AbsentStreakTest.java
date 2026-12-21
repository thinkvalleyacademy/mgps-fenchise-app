package com.mgps.report;

import com.mgps.student.entity.AttendanceStatus;
import com.mgps.student.entity.StudentAttendance;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AbsentStreakTest {

    private static List<StudentAttendance> marks(String pattern) {
        // One letter per marked school day, oldest first: P present, A absent, L leave. Shuffled order on purpose.
        List<StudentAttendance> list = new ArrayList<>();
        LocalDate d = LocalDate.of(2026, 11, 2);
        for (char c : pattern.toCharArray()) {
            StudentAttendance a = new StudentAttendance();
            a.setAttendanceDate(d);
            a.setStatus(c == 'P' ? AttendanceStatus.PRESENT : c == 'A' ? AttendanceStatus.ABSENT : AttendanceStatus.LEAVE);
            list.add(0, a);
            d = d.plusDays(d.getDayOfWeek().getValue() == 5 ? 3 : 1); // weekends have no mark and don't break a run
        }
        return list;
    }

    @Test
    void longestAndCurrentRuns() {
        assertThat(ReportService.absentStreaks(marks("PAAAPAAPP"))).containsExactly(3, 0);
        assertThat(ReportService.absentStreaks(marks("PPAAAA"))).containsExactly(4, 4);
        assertThat(ReportService.absentStreaks(marks("AALAA"))).containsExactly(2, 2);
        assertThat(ReportService.absentStreaks(List.of())).containsExactly(0, 0);
    }
}
