package com.mgps.postgres;

import com.mgps.school.service.DatabaseProvisioningService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Applies every tenant Flyway migration to a brand-new Postgres database, the same
 * way {@link DatabaseProvisioningService#migrateTenantSchema} does when a school is
 * onboarded. Catches broken SQL in db/migration/tenant before it reaches a real school.
 */
class TenantMigrationPostgresTest {

    private static final String HOST_URL = "jdbc:postgresql://localhost:5432/";
    private static final String USERNAME = "postgres";
    private static final String PASSWORD = "postgres123";

    private String databaseName;

    @BeforeEach
    void createFreshDatabase() throws Exception {
        databaseName = "mgps_migration_test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        try (Connection connection = DriverManager.getConnection(HOST_URL + "postgres", USERNAME, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + databaseName);
        }
    }

    @AfterEach
    void dropDatabase() throws Exception {
        try (Connection connection = DriverManager.getConnection(HOST_URL + "postgres", USERNAME, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + databaseName + " WITH (FORCE)");
        }
    }

    @Test
    void allTenantMigrationsApplyToAnEmptyDatabase() throws Exception {
        Flyway flyway = Flyway.configure()
            .dataSource(HOST_URL + databaseName, USERNAME, PASSWORD)
            .locations(DatabaseProvisioningService.getTenantMigrationLocations())
            .baselineOnMigrate(true)
            .load();

        MigrateResult result = flyway.migrate();

        assertThat(result.success).isTrue();
        assertThat(flyway.info().pending()).isEmpty();

        try (Connection connection = DriverManager.getConnection(HOST_URL + databaseName, USERNAME, PASSWORD);
             Statement statement = connection.createStatement();
             ResultSet tables = statement.executeQuery(
                 "select count(*) from information_schema.tables " +
                 "where table_schema = 'public' and table_name in " +
                 "('students', 'staff_members', 'fee_structures', 'exam_schedules', 'announcements', 'notifications', " +
                 "'exam_progress_reports', 'exam_skill_ratings', 'teacher_class_assignments', 'parent_student_links', " +
                 "'curriculum_weeks', 'curriculum_class_weeks', 'curriculum_day_plans', 'curriculum_periods', 'parent_alert_log')")) {
            assertThat(tables.next()).isTrue();
            assertThat(tables.getInt(1)).isEqualTo(15);
        }
    }
}
