package com.mgps.communication.service;

import com.mgps.school.entity.SchoolStatus;
import com.mgps.school.repository.SchoolRepository;
import com.mgps.tenant.TenantExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** Sends notices scheduled for later once their time comes (checked every minute). */
@Component
public class AnnouncementScheduler {

    private static final Logger log = LoggerFactory.getLogger(AnnouncementScheduler.class);

    private final SchoolRepository schoolRepository;
    private final TenantExecutionService tenantExecutionService;
    private final AnnouncementService announcementService;

    public AnnouncementScheduler(SchoolRepository schoolRepository, TenantExecutionService tenantExecutionService,
                                 AnnouncementService announcementService) {
        this.schoolRepository = schoolRepository;
        this.tenantExecutionService = tenantExecutionService;
        this.announcementService = announcementService;
    }

    @Scheduled(fixedDelayString = "${announcements.publish-check-ms:60000}", initialDelayString = "${announcements.publish-check-ms:60000}")
    public void publishDue() {
        LocalDateTime now = LocalDateTime.now();
        tenantExecutionService.inMaster(() -> schoolRepository.findAllWithSubscriptionPlan().stream()
            .filter(school -> school.getStatus() == SchoolStatus.ACTIVE)
            .forEach(school -> {
                try {
                    int sent = tenantExecutionService.inTenant(school, () -> announcementService.publishDue(now));
                    if (sent > 0) log.info("Sent {} scheduled notice(s) for school {}", sent, school.getName());
                } catch (RuntimeException ex) {
                    log.error("Scheduled notices failed for school {} ({})", school.getName(), school.getId(), ex);
                }
            }));
    }
}
