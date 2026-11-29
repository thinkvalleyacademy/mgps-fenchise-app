package com.mgps.postgres;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgps.audit.ActivityLogService;
import com.mgps.audit.ActivityLogService.ActivityLogRecord;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityLogSearchPostgresTest {

    @Test
    void filtersBySchoolAndActionPrefixNewestFirst() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
            "jdbc:postgresql://localhost:5432/mgps_master", "postgres", "postgres123");
        ActivityLogService service = new ActivityLogService(new JdbcTemplate(dataSource), new ObjectMapper());

        UUID schoolA = UUID.randomUUID();
        UUID schoolB = UUID.randomUUID();
        service.record(schoolA, null, "admin@school-a.in", "USER_CREATED", "USER", UUID.randomUUID(), Map.of("role", "TEACHER"));
        service.record(schoolA, null, "admin@school-a.in", "USER_STATUS_CHANGED", "USER", UUID.randomUUID(), Map.of());
        service.record(schoolA, null, "admin@school-a.in", "SCHOOL_UPDATED", "SCHOOL", schoolA, Map.of());
        service.record(schoolB, null, "admin@school-b.in", "USER_CREATED", "USER", UUID.randomUUID(), Map.of());

        List<ActivityLogRecord> userEventsA = service.search(schoolA, "user_", 50);
        assertThat(userEventsA).extracting(ActivityLogRecord::action)
            .containsExactly("USER_STATUS_CHANGED", "USER_CREATED");
        assertThat(userEventsA).allSatisfy(r -> assertThat(r.actorEmail()).doesNotContain("admin@"));

        assertThat(service.search(schoolA, null, 50)).hasSize(3);
        assertThat(service.search(schoolB, "USER", 50)).hasSize(1);
    }
}
