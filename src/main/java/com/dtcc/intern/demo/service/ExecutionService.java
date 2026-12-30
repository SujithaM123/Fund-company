package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.AccountFact;
import com.dtcc.intern.demo.dto.HoldingFact;
import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.OrderFact;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.dto.PricingResult;
import com.dtcc.intern.demo.dto.SecurityFact;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.entity.ConfirmedOrderExchangeChild;
import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.Nav;
import com.dtcc.intern.demo.entity.OrderStatus;
import com.dtcc.intern.demo.entity.OrderTypeCode;
import com.dtcc.intern.demo.entity.PositionMaster;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.OrderStatusHistoryRepository;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Final validation, pricing and atomic execution. Every order runs in its own transaction:
 *
 * 1. the order row is locked (SELECT ... FOR UPDATE) and its status re-checked;
 * 2. the affected position rows are locked in (account, security) order;
 * 3. Java prices the order, then Drools validates actual holdings and priced values;
 * 4. a business failure stores REJECTED + history + rejection outbox and changes no holding;
 * 5. success stores PRICED/CONFIRMED history, the confirmation (and exchange child), every
 *    position change and the confirmation outbox together.
 *
 * Any technical error rolls the whole transaction back (both exchange legs included) and leaves
 * the order WAITING_FOR_NAV for a safe retry. A missing NAV is never a rejection.
 */
@Service
public class ExecutionService {

    private static final Logger log = LoggerFactory.getLogger(ExecutionService.class);

    public enum Outcome { CONFIRMED, REJECTED, WAITING_FOR_NAV, SKIPPED }

    private final InboundOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final NavService navService;
    private final MasterDataRepository masterDataRepository;
    private final PositionRepository positionRepository;
    private final ConfirmedOrderRepository confirmedOrderRepository;
    private final PricingService pricingService;
    private final RuleEngineService ruleEngine;
    private final OutboxService outboxService;
    private final TransactionTemplate tx;

    public ExecutionService(InboundOrderRepository orderRepository,
                            OrderStatusHistoryRepository historyRepository,
                            NavService navService,
                            MasterDataRepository masterDataRepository,
                            PositionRepository positionRepository,
                            ConfirmedOrderRepository confirmedOrderRepository,
                            PricingService pricingService,
                            RuleEngineService ruleEngine,
                            OutboxService outboxService,
                            TransactionTemplate tx) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.navService = navService;
        this.masterDataRepository = masterDataRepository;
        this.positionRepository = positionRepository;
        this.confirmedOrderRepository = confirmedOrderRepository;
        this.pricingService = pricingService;
        this.ruleEngine = ruleEngine;
        this.outboxService = outboxService;
        this.tx = tx;
    }

    /**
     * Executes every WAITING_FOR_NAV order of the trade date chronologically (received_at, then
     * reference_id). Blocked while an earlier trade date still holds unresolved orders.
     */
    public PhaseResult executeTradeDate(LocalDate tradeDate) {
        int unresolvedEarlier = orderRepository.countUnresolvedBefore(tradeDate);
        if (unresolvedEarlier > 0) {
            throw new PhaseBlockedException(unresolvedEarlier + " order(s) on earlier trade dates are not yet CONFIRMED/REJECTED; "
                    + "resolve them before executing " + tradeDate);
        }

        int confirmed = 0;
        int rejected = 0;
        int waiting = 0;
        int skipped = 0;
        List<String> failures = new ArrayList<>();
        for (InboundOrderMaster candidate : orderRepository.findByTradeDateAndStatus(tradeDate, OrderStatus.WAITING_FOR_NAV.name())) {
            try {
                switch (executeOrder(candidate.referenceId())) {
                    case CONFIRMED -> confirmed++;
                    case REJECTED -> rejected++;
                    case WAITING_FOR_NAV -> waiting++;
                    case SKIPPED -> skipped++;
                }
            } catch (RuntimeException e) {
                log.error("Execution failed for {} - rolled back, order stays WAITING_FOR_NAV and can be retried", candidate.referenceId(), e);
                failures.add("Technical failure for " + candidate.referenceId() + " (rolled back, retryable): " + e.getMessage());
            }
        }

        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("confirmed", confirmed);
        counts.put("rejected", rejected);
        counts.put("stillWaitingForNav", waiting);
        counts.put("skipped", skipped);
        counts.put("failed", failures.size());
        List<String> messages = new ArrayList<>();
        messages.add(confirmed + " confirmed, " + rejected + " rejected, " + waiting + " waiting for NAV, " + skipped + " already handled");
        messages.addAll(failures);
        return new PhaseResult("EXECUTE", tradeDate, failures.isEmpty() ? PhaseResult.COMPLETED : PhaseResult.PARTIAL, counts, messages);
    }

    /** One order, one transaction. Safe to call repeatedly and concurrently from the API, the scheduler or a future MQ listener. */
    public Outcome executeOrder(String referenceId) {
        return tx.execute(status -> doExecute(referenceId));
    }

    private Outcome doExecute(String referenceId) {
        InboundOrderMaster master = orderRepository.lockMaster(referenceId)
                .orElseThrow(() -> new IllegalStateException("Order disappeared mid-run: " + referenceId));
        if (!OrderStatus.WAITING_FOR_NAV.name().equals(master.status())) {
            return Outcome.SKIPPED;
        }

        Optional<Nav> sourceNav = navService.findNav(master.securityId(), master.tradeDate());
        if (sourceNav.isEmpty()) {
            return Outcome.WAITING_FOR_NAV;
        }
        InboundOrderView view = orderRepository.toView(master);
        OrderTypeCode type = parseType(master.orderTypeCode());
        boolean exchange = type == OrderTypeCode.E01 && view.exchangeChild() != null;
        String destinationId = exchange ? view.exchangeChild().destinationSecurityId() : null;
        Optional<Nav> destinationNav = Optional.empty();
        if (exchange) {
            destinationNav = navService.findNav(destinationId, master.tradeDate());
            if (destinationNav.isEmpty()) {
                return Outcome.WAITING_FOR_NAV;
            }
        }

        // Lock the positions (same account, ascending security id) before reading any balance.
        TreeSet<String> securityIds = new TreeSet<>();
        securityIds.add(master.securityId());
        if (exchange) {
            securityIds.add(destinationId);
        }
        Map<String, BigDecimal> lockedUnits = new TreeMap<>();
        for (String securityId : securityIds) {
            lockedUnits.put(securityId, positionRepository.findPositionForUpdate(master.distAccId(), securityId)
                    .map(PositionMaster::currentUnits).orElse(BigDecimal.ZERO));
        }
        BigDecimal holdings = lockedUnits.get(master.securityId());

        // Java prices; Drools decides whether the priced order is acceptable.
        BigDecimal nav = sourceNav.get().navValue();
        PricingResult priced = price(type, view, holdings, nav, destinationNav.map(Nav::navValue).orElse(null), destinationId);
        HoldingFact holdingFact = priced == null
                ? new HoldingFact(holdings, nav, holdings.multiply(nav), BigDecimal.ZERO, BigDecimal.ZERO, null)
                : new HoldingFact(holdings, nav, holdings.multiply(nav), priced.units(), priced.amount(), priced.destinationUnits());
        SecurityFact destinationFact = destinationId == null ? null : SecurityFact.from(SecurityFact.DESTINATION, destinationId,
                masterDataRepository.findSecurity(destinationId).orElse(null));
        ValidationResult validation = ruleEngine.validateFinal(
                OrderFact.from(OrderFact.FINAL, view, false),
                AccountFact.from(master.distAccId(), masterDataRepository.findDistributorAccount(master.distAccId()).orElse(null)),
                SecurityFact.from(SecurityFact.SOURCE, master.securityId(), masterDataRepository.findSecurity(master.securityId()).orElse(null)),
                destinationFact, holdingFact);

        if (!validation.valid()) {
            orderRepository.updateStatus(referenceId, OrderStatus.REJECTED.name());
            historyRepository.append(referenceId, OrderStatus.REJECTED.name(), validation.ruleCode() + ": " + validation.reason());
            outboxService.recordRejection(master, "FINAL", validation.ruleCode(), validation.reason());
            return Outcome.REJECTED;
        }
        confirm(master, type, priced, destinationId);
        return Outcome.CONFIRMED;
    }

    private void confirm(InboundOrderMaster master, OrderTypeCode type, PricingResult priced, String destinationId) {
        String referenceId = master.referenceId();
        orderRepository.updateStatus(referenceId, OrderStatus.PRICED.name());
        historyRepository.append(referenceId, OrderStatus.PRICED.name(), "Priced at NAV " + priced.nav());

        confirmedOrderRepository.insertConfirmedMaster(referenceId, master.orderTypeCode(), priced.nav(), priced.units(), priced.amount());
        ConfirmedOrderExchangeChild exchangeChild = null;
        if (type == OrderTypeCode.E01) {
            confirmedOrderRepository.insertConfirmedExchangeChild(referenceId, priced.destinationNav(), priced.destinationUnits());
            exchangeChild = new ConfirmedOrderExchangeChild(referenceId, priced.destinationNav(), priced.destinationUnits());
        }

        // Position changes, applied in ascending security order: both exchange legs live in this one transaction.
        Map<String, BigDecimal> deltas = new TreeMap<>();
        deltas.put(master.securityId(), type == OrderTypeCode.P01 ? priced.units() : priced.units().negate());
        if (type == OrderTypeCode.E01) {
            deltas.put(destinationId, priced.destinationUnits());
        }
        deltas.forEach((securityId, delta) -> positionRepository.applyDelta(master.distAccId(), securityId, delta));

        orderRepository.updateStatus(referenceId, OrderStatus.CONFIRMED.name());
        historyRepository.append(referenceId, OrderStatus.CONFIRMED.name(), "Order confirmed");

        ConfirmedOrderMaster confirmed = confirmedOrderRepository.findConfirmedMaster(referenceId)
                .orElseThrow(() -> new IllegalStateException("Confirmation vanished for " + referenceId));
        outboxService.recordConfirmation(master, confirmed, exchangeChild, destinationId);
    }

    /** Prices from the stored child rows, or returns null when the order shape is wrong (the rules then reject it). */
    private PricingResult price(OrderTypeCode type, InboundOrderView view, BigDecimal holdings, BigDecimal nav,
                                BigDecimal destinationNav, String destinationId) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case P01 -> view.amountChild() == null ? null : pricingService.pricePurchase(view.amountChild().amount(), nav);
            case R01 -> view.amountChild() == null ? null : pricingService.priceRedemptionByAmount(view.amountChild().amount(), nav);
            case R02 -> view.sharesChild() == null ? null : pricingService.priceRedemptionByShares(view.sharesChild().shares(), nav);
            case R03 -> pricingService.priceFullLiquidation(holdings, nav);
            case E01 -> view.exchangeChild() == null || destinationNav == null ? null
                    : pricingService.priceExchange(view.exchangeChild().shares(), nav, destinationNav, destinationId);
        };
    }

    private static OrderTypeCode parseType(String code) {
        for (OrderTypeCode type : OrderTypeCode.values()) {
            if (type.name().equals(code)) {
                return type;
            }
        }
        return null;
    }
}
