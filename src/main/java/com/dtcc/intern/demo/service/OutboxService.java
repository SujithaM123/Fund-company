package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.AckPayload;
import com.dtcc.intern.demo.dto.ConfirmationPayload;
import com.dtcc.intern.demo.dto.RejectionPayload;
import com.dtcc.intern.demo.entity.ConfirmedOrderExchangeChild;
import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.OutboxEventType;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.repository.Ids;
import com.dtcc.intern.demo.repository.OutboxRepository;
import org.springframework.stereotype.Service;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Builds and persists the intended outgoing JSON payloads. Nothing is sent in this phase; a
 * future transport adapter reads the PENDING rows and retries with the same stable event id.
 *
 * Event ids are deterministic and at most 30 characters (the outbox_id column width), so
 * recording the same event twice is a no-op enforced by the primary key:
 * ACK-/REJ-/CNF- + order reference (a digest of it when too long). RECON_RESULT events are
 * added with reconciliation in a later milestone.
 */
@Service
public class OutboxService {

    private final OutboxRepository outboxRepository;
    private final JsonMapper mapper = JsonMapper.builder().enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN).build();

    public OutboxService(OutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    public void recordAck(InboundOrderMaster master) {
        String id = Ids.stableId("ACK-", master.referenceId());
        persist(id, OutboxEventType.ACK, new AckPayload(id, OutboxEventType.ACK.name(), master.referenceId(), master.batchId(),
                master.messageId(), master.orderTypeCode(), master.distAccId(), master.securityId(), master.tradeDate(), "ACK"));
    }

    public void recordRejection(InboundOrderMaster master, String stage, RuleCode ruleCode, String reason) {
        String id = Ids.stableId("REJ-", master.referenceId());
        persist(id, OutboxEventType.REJECTION, new RejectionPayload(id, OutboxEventType.REJECTION.name(), master.referenceId(),
                master.batchId(), master.messageId(), master.orderTypeCode(), master.distAccId(), master.securityId(),
                master.tradeDate(), "REJECTED", stage, ruleCode != null ? ruleCode.name() : null, reason));
    }

    public void recordConfirmation(InboundOrderMaster master, ConfirmedOrderMaster confirmed,
                                   ConfirmedOrderExchangeChild exchangeChild, String destinationSecurityId) {
        String id = Ids.stableId("CNF-", master.referenceId());
        persist(id, OutboxEventType.CONFIRMATION, new ConfirmationPayload(id, OutboxEventType.CONFIRMATION.name(),
                master.referenceId(), master.batchId(), master.messageId(), master.orderTypeCode(), master.distAccId(),
                master.securityId(), master.tradeDate(), "CONFIRMED", confirmed.nav(), confirmed.units(), confirmed.amount(),
                exchangeChild != null ? destinationSecurityId : null,
                exchangeChild != null ? exchangeChild.destinationNav() : null,
                exchangeChild != null ? exchangeChild.destinationUnits() : null));
    }

    private void persist(String outboxId, OutboxEventType type, Object payload) {
        outboxRepository.insertPendingIfAbsent(outboxId, type.name(), mapper.writeValueAsString(payload));
    }
}
