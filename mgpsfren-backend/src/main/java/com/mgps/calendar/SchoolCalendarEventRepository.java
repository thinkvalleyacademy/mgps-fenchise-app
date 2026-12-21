package com.mgps.calendar;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface SchoolCalendarEventRepository extends JpaRepository<SchoolCalendarEvent, UUID> {
    /** Events overlapping [from, to]. */
    List<SchoolCalendarEvent> findBySchoolIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDate(
        UUID schoolId, LocalDate to, LocalDate from);
}
