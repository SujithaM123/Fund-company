package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.entity.DailyPosition;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fund/security-level daily aggregation across accounts. The account-level position master is
 * maintained by ExecutionService inside each order's transaction; this service only builds the
 * daily roll-up: Closing = Opening + Buy - Sell, where exchange-in counts as buy and
 * exchange-out as sell.
 */
@Service
public class PositionService {

    private final InboundOrderRepository orderRepository;
    private final ConfirmedOrderRepository confirmedOrderRepository;
    private final PositionRepository positionRepository;
    private final MasterDataRepository masterDataRepository;
    private final TransactionTemplate tx;
    private final TradingCalendarService calendar;
    private final Clock clock;

    public PositionService(InboundOrderRepository orderRepository,
                           ConfirmedOrderRepository confirmedOrderRepository,
                           PositionRepository positionRepository,
                           MasterDataRepository masterDataRepository,
                           TransactionTemplate tx,
                           TradingCalendarService calendar,
                           Clock clock) {
        this.orderRepository = orderRepository;
        this.confirmedOrderRepository = confirmedOrderRepository;
        this.positionRepository = positionRepository;
        this.masterDataRepository = masterDataRepository;
        this.tx = tx;
        this.calendar = calendar;
        this.clock = clock;
    }

    /**
     * Generates (or idempotently regenerates) the daily position row for every security of a closed trading day. The date must
     * be a trading day whose cutoff has passed (after it no order can still be assigned to it) and every order of the date, and
     * of earlier dates, must be CONFIRMED or REJECTED. Normally called by the scheduler, see DailyPositionAutomationService.
     * All rows are validated and written in one transaction: either every security is stored or none.
     */
    public PhaseResult generateDailyPositions(LocalDate businessDate) {
        if (!calendar.isTradingDay(businessDate)) {
            throw new IllegalArgumentException(businessDate + " is not a trading day (weekend or holiday): no daily positions are generated");
        }
        if (!calendar.cutoffPassed(businessDate, clock.instant())) {
            throw new PhaseBlockedException("The trading day " + businessDate + " has not reached its " + calendar.cutoff() + " "
                    + calendar.zone() + " cutoff yet");
        }
        int unresolvedEarlier = orderRepository.countUnresolvedBefore(businessDate);
        if (unresolvedEarlier > 0) {
            throw new PhaseBlockedException(unresolvedEarlier + " order(s) on earlier trade dates are not yet CONFIRMED/REJECTED");
        }
        int nonTerminal = orderRepository.countNonTerminalForDate(businessDate);
        if (nonTerminal > 0) {
            throw new PhaseBlockedException(nonTerminal + " order(s) for " + businessDate + " are not yet CONFIRMED/REJECTED");
        }

        int generated = tx.execute(status -> {
            boolean laterTradesExist = confirmedOrderRepository.existsConfirmedAfter(businessDate);
            int count = 0;
            for (Security security : masterDataRepository.findAllSecurities()) {
                generateForSecurity(security.securityId(), businessDate, laterTradesExist);
                count++;
            }
            return count;
        });
        return new PhaseResult("DAILY", businessDate, PhaseResult.COMPLETED, Map.of("generated", generated),
                List.of(generated + " daily position row(s) generated for " + businessDate));
    }

    private void generateForSecurity(String securityId, LocalDate businessDate, boolean laterTradesExist) {
        BigDecimal buy = confirmedOrderRepository.sumBuyUnits(securityId, businessDate);
        BigDecimal sell = confirmedOrderRepository.sumSellUnits(securityId, businessDate);
        BigDecimal currentTotal = positionRepository.sumCurrentUnitsBySecurity(securityId);

        LocalDate previousDate = calendar.previousTradingDay(businessDate);
        Optional<DailyPosition> previous = positionRepository.findDailyPosition(securityId, previousDate);
        BigDecimal opening;
        if (previous.isPresent()) {
            opening = previous.get().closingUnits();
        } else {
            // No baseline: accepted only for a verified zero-opening fund. That check compares against
            // current holdings, which describe this date only if no later trade has been confirmed.
            BigDecimal impliedOpening = currentTotal.subtract(buy).add(sell);
            if (laterTradesExist || impliedOpening.signum() != 0) {
                throw new PhaseBlockedException("No daily position for " + securityId + " on " + previousDate
                        + " and the opening balance cannot be verified as zero - provide a baseline daily row first");
            }
            opening = BigDecimal.ZERO;
        }

        BigDecimal closing = opening.add(buy).subtract(sell);
        // Holdings match the daily closing only while nothing later has been confirmed.
        if (!laterTradesExist && closing.compareTo(currentTotal) != 0) {
            throw new PhaseBlockedException("Daily closing " + closing + " for " + securityId + " on " + businessDate
                    + " does not match the position master total " + currentTotal);
        }
        positionRepository.upsertDailyPosition(securityId, businessDate, opening, buy, sell, closing);
    }
}
