package com.dtcc.intern.demo.scheduler;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.service.NavService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Generates the day's NAV automatically at the configured market close on weekdays (default 16:00 America/New_York,
 * both configurable). Milestone 3: it only calls {@link NavService#generateNav}; pricing, confirmation and daily positions
 * are added to the scheduled workflow in later milestones. It never bootstraps missing NAV history (a security without a
 * previous trading day NAV is skipped and reported) and never overwrites a posted NAV, so restarts and reruns are safe.
 * Disabled unless fc.scheduler.enabled=true. The business date is "today" in the configured zone.
 */
@Component
@ConditionalOnProperty(name = "fc.scheduler.enabled", havingValue = "true")
public class NavScheduler {

    private static final Logger log = LoggerFactory.getLogger(NavScheduler.class);

    private final NavService navService;
    private final Clock clock;
    private final ZoneId zone;

    public NavScheduler(NavService navService, Clock clock, @Value("${fc.scheduler.zone:America/New_York}") String zone) {
        this.navService = navService;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(cron = "${fc.scheduler.cron:0 0 16 * * MON-FRI}", zone = "${fc.scheduler.zone:America/New_York}")
    public void run() {
        LocalDate businessDate = LocalDate.now(clock.withZone(zone));
        log.info("Scheduled NAV generation starting for {}", businessDate);
        try {
            PhaseResult result = navService.generateNav(businessDate, null, null);
            log.info("Scheduled NAV generation for {} finished: {}", businessDate, result.counts());
            result.messages().stream().skip(1).forEach(m -> log.warn("Scheduled NAV generation for {}: {}", businessDate, m));
        } catch (RuntimeException e) {
            // Never let one failed run kill the scheduler thread; NAV generation is idempotent and can be rerun.
            log.error("Scheduled NAV generation for {} failed; it can be rerun safely (POST /api/phases/nav)", businessDate, e);
        }
    }
}
