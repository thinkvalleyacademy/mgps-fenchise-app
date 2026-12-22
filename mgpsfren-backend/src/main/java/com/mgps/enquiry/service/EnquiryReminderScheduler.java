package com.mgps.enquiry.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Morning and afternoon: follow-ups due, and new enquiries nobody has called back within a day. */
@Component
public class EnquiryReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(EnquiryReminderScheduler.class);
    private final EnquiryService service;

    public EnquiryReminderScheduler(EnquiryService service) {
        this.service = service;
    }

    @Scheduled(cron = "${enquiries.cron:0 30 9,15 * * *}", zone = "Asia/Kolkata")
    public void run() {
        try {
            int n = service.sendReminders();
            if (n > 0) log.info("Enquiry reminders sent: {}", n);
        } catch (RuntimeException ex) {
            log.warn("Enquiry reminders failed: {}", ex.getMessage());
        }
    }
}
