package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides which daily positions are due and generates them, in trading-day order, using {@link PositionService}.
 * <p>
 * It is stateless and derives everything from the database, so it is safe to call as often as wanted, after a restart, and
 * after missed runs: it starts at the trading day after the latest stored daily position (or at the latest closed trading
 * day when there is none) and walks forward over trading days only, up to the latest day whose cutoff has passed. Weekends and
 * holidays are never visited. At the first day that cannot be generated yet (orders still not CONFIRMED/REJECTED) it stops and
 * reports BLOCKED; the next call resumes there, so nothing incorrect is ever written and later days are never generated before
 * earlier ones. Regeneration is an upsert, so concurrent or repeated calls cannot create duplicate records.
 */
@Service
public class DailyPositionAutomationService {

    private static final Logger log = LoggerFactory.getLogger(DailyPositionAutomationService.class);

    private final PositionService positionService;
    private final PositionRepository positionRepository;
    private final TradingCalendarService calendar;
    private final Clock clock;

    public DailyPositionAutomationService(PositionService positionService, PositionRepository positionRepository,
                                          TradingCalendarService calendar, Clock clock) {
        this.positionService = positionService;
        this.positionRepository = positionRepository;
        this.calendar = calendar;
        this.clock = clock;
    }

    /** Generates every daily position that is due now. One result per trading day attempted (COMPLETED, or BLOCKED for the day that stopped the run). */
    public List<PhaseResult> generateDue() {
        List<PhaseResult> results = new ArrayList<>();
        LocalDate latestClosed = calendar.latestClosedTradingDay(clock.instant());
        LocalDate lastGenerated = positionRepository.findLatestDailyDate();
        LocalDate date = lastGenerated == null ? latestClosed : calendar.nextTradingDay(lastGenerated);

        while (!date.isAfter(latestClosed)) {
            try {
                PhaseResult result = positionService.generateDailyPositions(date);
                results.add(result);
                log.info("Daily positions generated for {}: {}", date, result.counts());
            } catch (PhaseBlockedException e) {
                log.info("Daily positions for {} are waiting: {}", date, e.getMessage());
                results.add(new PhaseResult("DAILY", date, PhaseResult.BLOCKED, java.util.Map.of(), List.of(e.getMessage())));
                break;
            }
            date = calendar.nextTradingDay(date);
        }
        return results;
    }
}
