package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.entity.DistributorAccount;
import com.dtcc.intern.demo.entity.InboundOrderAmountChild;
import com.dtcc.intern.demo.entity.InboundOrderExchangeChild;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.MessageInbox;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.MessageInboxRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Java structural checks + fact loading, with the real Drools rules behind it. */
class ReceiptValidationServiceTest {

    private static RuleEngineService rules;

    private MessageInboxRepository inbox;
    private MasterDataRepository masterData;
    private ConfirmedOrderRepository confirmed;
    private ReceiptValidationService service;

    @BeforeAll
    static void startRules() {
        rules = new RuleEngineService();
    }

    @BeforeEach
    void setUp() {
        inbox = mock(MessageInboxRepository.class);
        masterData = mock(MasterDataRepository.class);
        confirmed = mock(ConfirmedOrderRepository.class);
        service = new ReceiptValidationService(inbox, masterData, confirmed, rules);
        when(inbox.findById("MSG1")).thenReturn(Optional.of(new MessageInbox("MSG1", "ORDER_BATCH", LocalDateTime.now(), "RECEIVED")));
        when(masterData.findDistributorAccount("ACC1")).thenReturn(Optional.of(new DistributorAccount("ACC1", "n", "1", "O", true)));
        when(masterData.findSecurity("SEC1")).thenReturn(Optional.of(new Security("SEC1", "d", "FF1", "USD", new BigDecimal("1000"), true)));
        when(masterData.findSecurity("SEC2")).thenReturn(Optional.of(new Security("SEC2", "d", "FF1", "USD", new BigDecimal("500"), true)));
    }

    private InboundOrderMaster master(String type, String batch) {
        return new InboundOrderMaster("R1", "MSG1", batch, type, "ACC1", "SEC1", LocalDate.of(2026, 12, 17), LocalDateTime.now(), "RECEIVED");
    }

    @Test
    void validPurchase_passes() {
        InboundOrderView view = new InboundOrderView(master("P01", "B1"), new InboundOrderAmountChild("R1", new BigDecimal("5000"), "USD"), null, null);
        assertThat(service.validate(view).valid()).isTrue();
    }

    @Test
    void validExchange_loadsDestinationSecurity() {
        InboundOrderView view = new InboundOrderView(master("E01", "B1"), null, null, new InboundOrderExchangeChild("R1", "SEC2", new BigDecimal("30")));
        assertThat(service.validate(view).valid()).isTrue();
    }

    @Test
    void exchangeToUnknownDestination_failsSecurityActive() {
        when(masterData.findSecurity("SEC9")).thenReturn(Optional.empty());
        InboundOrderView view = new InboundOrderView(master("E01", "B1"), null, null, new InboundOrderExchangeChild("R1", "SEC9", new BigDecimal("30")));
        assertThat(service.validate(view).ruleCode()).isEqualTo(RuleCode.FC_SEC_ACTIVE);
    }

    @Test
    void missingInboxMessage_isStructuralContractFailure() {
        when(inbox.findById("MSG1")).thenReturn(Optional.empty());
        InboundOrderView view = new InboundOrderView(master("P01", "B1"), new InboundOrderAmountChild("R1", new BigDecimal("5000"), "USD"), null, null);
        assertThat(service.validate(view).ruleCode()).isEqualTo(RuleCode.FC_CONTRACT);
    }

    @Test
    void snapshotMessageUsedAsOrderBatch_isContractFailure() {
        when(inbox.findById("MSG1")).thenReturn(Optional.of(new MessageInbox("MSG1", "POSITION_SNAPSHOT", LocalDateTime.now(), "RECEIVED")));
        InboundOrderView view = new InboundOrderView(master("P01", "B1"), new InboundOrderAmountChild("R1", new BigDecimal("5000"), "USD"), null, null);
        assertThat(service.validate(view).ruleCode()).isEqualTo(RuleCode.FC_CONTRACT);
    }

    @Test
    void blankBatchId_isContractFailure() {
        InboundOrderView view = new InboundOrderView(master("P01", " "), new InboundOrderAmountChild("R1", new BigDecimal("5000"), "USD"), null, null);
        assertThat(service.validate(view).ruleCode()).isEqualTo(RuleCode.FC_CONTRACT);
    }

    @Test
    void existingConfirmation_isFlaggedAsDuplicate() {
        when(confirmed.exists("R1")).thenReturn(true);
        InboundOrderView view = new InboundOrderView(master("P01", "B1"), new InboundOrderAmountChild("R1", new BigDecimal("5000"), "USD"), null, null);
        ValidationResult result = service.validate(view);
        assertThat(result.ruleCode()).isEqualTo(RuleCode.FC_DUPLICATE);
    }

    @Test
    void unknownOrderType_isContractFailure() {
        InboundOrderView view = new InboundOrderView(master("ZZZ", "B1"), null, null, null);
        assertThat(service.validate(view).ruleCode()).isEqualTo(RuleCode.FC_CONTRACT);
    }
}
