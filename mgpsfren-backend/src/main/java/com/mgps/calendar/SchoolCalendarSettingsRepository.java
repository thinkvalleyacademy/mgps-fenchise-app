package com.mgps.calendar;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SchoolCalendarSettingsRepository extends JpaRepository<SchoolCalendarSettings, UUID> {
}
