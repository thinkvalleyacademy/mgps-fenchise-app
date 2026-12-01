package com.mgps.alerts;

import com.mgps.school.entity.School;
import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;

/** Runs the parent notices for every active school once a day (11:00 IST by default). */
@Service
@EnableConfigurationProperties(ParentAlertProperties.class)
public class ParentAlertScheduler {

    private static final Logger log = LoggerFactory.getLogger(ParentAlertScheduler.class);

    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenantExecutionService;
    private final ParentAlertService alertService;
    private final ZoneId zone;

    public ParentAlertScheduler(SchoolRepository schoolRepository, TenantExecutionService tenantExecutionService,
                                ParentAlertService alertService, @Value("${alerts.zone:Asia/Kolkata}") String zone) {
        this.schoolRepository = schoolRepository;
        this.tenantExecutionService = tenantExecutionService;
        this.alertService = alertService;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(cron = "${alerts.cron:0 0 11 * * *}", zone = "${alerts.zone:Asia/Kolkata}")
    public void runDaily() {
        LocalDate today = LocalDate.now(zone);
        tenantExecutionService.inMaster(() -> schoolRepository.findAllWithSubscriptionPlan().stream()
            .filter(school -> school.getStatus() == SchoolStatus.ACTIVE)
            .forEach(school -> runSchool(school, today)));
    }

    private void runSchool(School school, LocalDate today) {
        try {
            ParentAlertService.AlertRunResult result =
                tenantExecutionService.inTenant(school, () -> alertService.runForSchool(school.getId(), today));
            log.info("Parent notices for school {} ({}): {}", school.getName(), school.getId(), result);
        } catch (RuntimeException ex) {
            log.error("Parent notices failed for school {} ({})", school.getName(), school.getId(), ex);
        }
    }
}
