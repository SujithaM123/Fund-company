package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.InboxStatus;
import com.dtcc.intern.demo.entity.OrderStatus;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MessageInboxRepository;
import com.dtcc.intern.demo.repository.OrderStatusHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * RECEIPT phase. Each order is processed in its own transaction: the order row is locked and its
 * status re-checked, so a rerun, a concurrent runner or a redelivered input never validates or
 * ACKs an order twice, and one failing order never stops the others.
 */
@Service
public class ReceiptProcessingService {

    private static final Logger log = LoggerFactory.getLogger(ReceiptProcessingService.class);

    public enum Outcome { VALIDATED, REJECTED, SKIPPED, REASSIGNED }

    private final InboundOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final MessageInboxRepository inboxRepository;
    private final ReceiptValidationService validationService;
    private final OutboxService outboxService;
    private final TradeDateAssignmentService tradeDateAssignment;
    private final TransactionTemplate tx;

    public ReceiptProcessingService(InboundOrderRepository orderRepository,
                                    OrderStatusHistoryRepository historyRepository,
                                    MessageInboxRepository inboxRepository,
                                    ReceiptValidationService validationService,
                                    OutboxService outboxService,
                                    TradeDateAssignmentService tradeDateAssignment,
                                    TransactionTemplate tx) {
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.inboxRepository = inboxRepository;
        this.validationService = validationService;
        this.outboxService = outboxService;
        this.tradeDateAssignment = tradeDateAssignment;
        this.tx = tx;
    }

    /** Processes every order of the trade date still RECEIVED, then settles the inbox status of the messages involved. */
    public PhaseResult processTradeDate(LocalDate tradeDate) {
        List<InboundOrderMaster> candidates = orderRepository.findByTradeDateAndStatus(tradeDate, OrderStatus.RECEIVED.name());
        Set<String> messageIds = new LinkedHashSet<>();
        candidates.forEach(c -> messageIds.add(c.messageId()));
        for (String messageId : messageIds) {
            inboxRepository.updateStatus(messageId, InboxStatus.PROCESSING.name());
        }

        int validated = 0;
        int rejected = 0;
        int skipped = 0;
        int reassigned = 0;
        List<String> messages = new ArrayList<>();
        Set<String> failedMessages = new LinkedHashSet<>();
        for (InboundOrderMaster candidate : candidates) {
            try {
                switch (processOrder(candidate.referenceId())) {
                    case VALIDATED -> validated++;
                    case REJECTED -> rejected++;
                    case SKIPPED -> skipped++;
                    case REASSIGNED -> reassigned++;
                }
            } catch (RuntimeException e) {
                log.error("Receipt processing failed for {} - rolled back, will be retried on the next run", candidate.referenceId(), e);
                failedMessages.add(candidate.messageId());
                messages.add("Technical failure for " + candidate.referenceId() + " (rolled back, retryable): " + e.getMessage());
            }
        }
        for (String messageId : messageIds) {
            settleInbox(messageId, failedMessages.contains(messageId));
        }

        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("validated", validated);
        counts.put("rejected", rejected);
        counts.put("skipped", skipped);
        counts.put("reassigned", reassigned);
        counts.put("failed", failedMessages.isEmpty() ? 0 : candidates.size() - validated - rejected - skipped - reassigned);
        messages.add(0, validated + " validated, " + rejected + " rejected, " + skipped + " already processed"
                + (reassigned > 0 ? ", " + reassigned + " moved to their valid trade date" : ""));
        return new PhaseResult("RECEIPT", tradeDate, counts.get("failed") > 0 ? PhaseResult.PARTIAL : PhaseResult.COMPLETED, counts, messages);
    }

    /** One order, one transaction. Safe to call repeatedly and concurrently. */
    public Outcome processOrder(String referenceId) {
        return tx.execute(status -> doProcess(referenceId));
    }

    private Outcome doProcess(String referenceId) {
        InboundOrderMaster master = orderRepository.lockMaster(referenceId)
                .orElseThrow(() -> new IllegalStateException("Order disappeared mid-run: " + referenceId));
        if (!OrderStatus.RECEIVED.name().equals(master.status())) {
            return Outcome.SKIPPED;
        }
        // Trading calendar first, separate from the business rules: an order never stays on a weekend, a holiday, a closed
        // day or a date its receipt time (cutoff) does not allow. It keeps status RECEIVED and is processed on its new date.
        LocalDate assigned = tradeDateAssignment.assign(master);
        if (!assigned.equals(master.tradeDate())) {
            orderRepository.updateTradeDate(referenceId, assigned);
            historyRepository.append(referenceId, OrderStatus.RECEIVED.name(), "Trade date moved from " + master.tradeDate() + " to " + assigned
                    + " (received " + master.receivedAt() + ", non-trading day or after the cutoff)");
            return Outcome.REASSIGNED;
        }
        historyRepository.append(referenceId, OrderStatus.RECEIVED.name(), "Order received for receipt validation");

        InboundOrderView view = orderRepository.toView(master);
        ValidationResult result = validationService.validate(view);
        if (result.valid()) {
            orderRepository.updateStatus(referenceId, OrderStatus.VALIDATED.name());
            historyRepository.append(referenceId, OrderStatus.VALIDATED.name(), "Receipt validation passed");
            orderRepository.updateStatus(referenceId, OrderStatus.WAITING_FOR_NAV.name());
            historyRepository.append(referenceId, OrderStatus.WAITING_FOR_NAV.name(), "Awaiting applicable NAV");
            outboxService.recordAck(master);
            return Outcome.VALIDATED;
        }
        orderRepository.updateStatus(referenceId, OrderStatus.REJECTED.name());
        historyRepository.append(referenceId, OrderStatus.REJECTED.name(), result.ruleCode() + ": " + result.reason());
        outboxService.recordRejection(master, "RECEIPT", result.ruleCode(), result.reason());
        return Outcome.REJECTED;
    }

    /** PROCESSED once every order of the message has left RECEIVED; FAILED when a technical failure left work behind. */
    private void settleInbox(String messageId, boolean failed) {
        if (failed) {
            inboxRepository.updateStatus(messageId, InboxStatus.FAILED.name());
        } else if (orderRepository.countByMessageAndStatus(messageId, OrderStatus.RECEIVED.name()) == 0) {
            inboxRepository.updateStatus(messageId, InboxStatus.PROCESSED.name());
        }
    }
}
