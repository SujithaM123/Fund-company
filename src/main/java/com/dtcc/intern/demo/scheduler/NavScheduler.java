package com.dtcc.intern.demo.scheduler;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.service.ExecutionService;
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
 * The automatic end-of-day workflow, at the configured market close on weekdays (default 16:00 America/New_York, both
 * configurable): (1) {@link NavService#generateNav} posts the day's NAV, then (2) {@link ExecutionService#executeTradeDate}
 * prices and confirms the day's WAITING_FOR_NAV orders. Both are the existing services, so pricing, final validation, the
 * atomic position update, missing-NAV handling (order stays WAITING_FOR_NAV), rollback and duplicate-execution protection
 * all behave exactly as for the manual endpoints. Execution starts only after NAV generation has returned; if NAV generation
 * itself fails (for example on a non-trading day or when the database is down) execution is skipped for that run.
 * Receipt validation is still a separate, manual step and daily positions, reconciliation, ActiveMQ and webhooks are later
 * milestones. A rerun or restart is safe: NAV is never overwritten and executed orders are never executed twice.
 * Disabled unless fc.scheduler.enabled=true. The business date is "today" in the configured zone.
 */
@Component
@ConditionalOnProperty(name = "fc.scheduler.enabled", havingValue = "true")
public class NavScheduler {

    private static final Logger log = LoggerFactory.getLogger(NavScheduler.class);

    private final NavService navService;
    private final ExecutionService executionService;
    private final Clock clock;
    private final ZoneId zone;

    public NavScheduler(NavService navService, ExecutionService executionService, Clock clock,
                        @Value("${fc.scheduler.zone:America/New_York}") String zone) {
        this.navService = navService;
        this.executionService = executionService;
        this.clock = clock;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(cron = "${fc.scheduler.cron:0 0 16 * * MON-FRI}", zone = "${fc.scheduler.zone:America/New_York}")
    public void run() {
        LocalDate businessDate = LocalDate.now(clock.withZone(zone));
        log.info("Scheduled end-of-day workflow starting for {}", businessDate);
        try {
            PhaseResult nav = navService.generateNav(businessDate, null, null);
            log.info("Scheduled NAV generation for {} finished: {}", businessDate, nav.counts());
            nav.messages().stream().skip(1).forEach(m -> log.warn("Scheduled NAV generation for {}: {}", businessDate, m));
        } catch (RuntimeException e) {
            // Never let one failed run kill the scheduler thread; NAV generation is idempotent and can be rerun.
            log.error("Scheduled NAV generation for {} failed; execution skipped. It can be rerun safely (NAV via SQL/scheduler, "
                    + "POST /api/phases/execute for orders)", businessDate, e);
            return;
        }
        try {
            PhaseResult execution = executionService.executeTradeDate(businessDate);
            log.info("Scheduled execution for {} finished ({}): {}", businessDate, execution.status(), execution.counts());
            execution.messages().stream().skip(1).forEach(m -> log.warn("Scheduled execution for {}: {}", businessDate, m));
        } catch (RuntimeException e) {
            // Includes PhaseBlockedException (an earlier trade date is unresolved). Nothing was changed; POST /api/phases/execute retries.
            log.error("Scheduled execution for {} did not run to completion; retry with POST /api/phases/execute?date={}", businessDate, businessDate, e);
        }
    }
}
