package com.dtcc.intern.demo.scheduler;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.service.DailyPositionAutomationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Generates daily positions automatically once a trading day has closed and all of its orders are terminal. It polls (every
 * 5 minutes by default, fc.daily.poll-cron in fc.calendar.zone) instead of firing once at the cutoff, so it retries while orders
 * are still processing, catches up after missed runs and recovers after a restart (it also runs shortly after startup). Each
 * poll is idempotent, see {@link DailyPositionAutomationService}. Uses the same master switch as the NAV scheduler
 * (fc.scheduler.enabled=true) and never throws, so a failed poll cannot stop the scheduler.
 */
@Component
@ConditionalOnProperty(name = "fc.scheduler.enabled", havingValue = "true")
public class DailyPositionScheduler {

    private static final Logger log = LoggerFactory.getLogger(DailyPositionScheduler.class);

    private final DailyPositionAutomationService automation;

    public DailyPositionScheduler(DailyPositionAutomationService automation) {
        this.automation = automation;
    }

    @Scheduled(cron = "${fc.daily.poll-cron:0 */5 * * * *}", zone = "${fc.calendar.zone:Asia/Kolkata}")
    public void poll() {
        run();
    }

    /** Shortly after startup: recover anything that became due while the application was down. */
    @Scheduled(initialDelayString = "${fc.daily.startup-delay-ms:30000}", fixedDelay = Long.MAX_VALUE)
    public void recoverOnStartup() {
        run();
    }

    void run() {
        try {
            List<PhaseResult> results = automation.generateDue();
            if (results.isEmpty()) {
                log.debug("No daily positions due");
            }
        } catch (RuntimeException e) {
            log.error("Automatic daily position generation failed; the next poll retries", e);
        }
    }
}
