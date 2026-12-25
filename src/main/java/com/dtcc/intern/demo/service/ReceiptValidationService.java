package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.AccountFact;
import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.OrderFact;
import com.dtcc.intern.demo.dto.SecurityFact;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.MessageInbox;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.MessageInboxRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Receipt-stage (before NAV) validation. Java performs the structural checks of the committed
 * order envelope and loads the master data; the business rules run in Drools.
 */
@Service
public class ReceiptValidationService {

    private final MessageInboxRepository inboxRepository;
    private final MasterDataRepository masterData;
    private final ConfirmedOrderRepository confirmedOrderRepository;
    private final RuleEngineService ruleEngine;

    public ReceiptValidationService(MessageInboxRepository inboxRepository, MasterDataRepository masterData,
                                    ConfirmedOrderRepository confirmedOrderRepository, RuleEngineService ruleEngine) {
        this.inboxRepository = inboxRepository;
        this.masterData = masterData;
        this.confirmedOrderRepository = confirmedOrderRepository;
        this.ruleEngine = ruleEngine;
    }

    public ValidationResult validate(InboundOrderView order) {
        InboundOrderMaster master = order.master();

        Optional<MessageInbox> inbox = inboxRepository.findById(master.messageId());
        if (inbox.isEmpty() || !"ORDER_BATCH".equals(inbox.get().messageType())) {
            return structuralFailure("Missing or wrong-typed inbox message for " + master.messageId());
        }
        if (master.batchId() == null || master.batchId().isBlank() || master.tradeDate() == null) {
            return structuralFailure("Missing batch_id or trade_date");
        }

        OrderFact orderFact = OrderFact.from(OrderFact.RECEIPT, order, confirmedOrderRepository.exists(master.referenceId()));
        AccountFact account = AccountFact.from(master.distAccId(), masterData.findDistributorAccount(master.distAccId()).orElse(null));
        SecurityFact source = SecurityFact.from(SecurityFact.SOURCE, master.securityId(),
                masterData.findSecurity(master.securityId()).orElse(null));
        SecurityFact destination = null;
        if (orderFact.destinationSecurityId() != null) {
            destination = SecurityFact.from(SecurityFact.DESTINATION, orderFact.destinationSecurityId(),
                    masterData.findSecurity(orderFact.destinationSecurityId()).orElse(null));
        }
        return ruleEngine.validateReceipt(orderFact, account, source, destination);
    }

    private static ValidationResult structuralFailure(String reason) {
        ValidationResult result = new ValidationResult();
        result.reject(RuleCode.FC_CONTRACT, reason);
        return result;
    }
}
