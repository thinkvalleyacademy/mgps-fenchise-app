package com.mgps.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Every morning: trials that ended, renewal invoices a week ahead, and reminders for unpaid invoices. */
@Component
public class BillingScheduler {
    private static final Logger log = LoggerFactory.getLogger(BillingScheduler.class);
    private final BillingService billing;

    public BillingScheduler(BillingService billing) {
        this.billing = billing;
    }

    @Scheduled(cron = "${billing.cron:0 0 8 * * *}", zone = "Asia/Kolkata")
    public void run() {
        try {
            var r = billing.runDaily(BillingService.today());
            if (r.values().stream().anyMatch(n -> n > 0)) log.info("Billing daily run: {}", r);
        } catch (RuntimeException ex) {
            log.warn("Billing daily run failed: {}", ex.getMessage());
        }
    }
}
