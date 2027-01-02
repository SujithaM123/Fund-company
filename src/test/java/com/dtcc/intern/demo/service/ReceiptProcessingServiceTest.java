package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.RecordingTransactionManager;
import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MessageInboxRepository;
import com.dtcc.intern.demo.repository.OrderStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReceiptProcessingServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);

    private InboundOrderRepository orderRepository;
    private OrderStatusHistoryRepository historyRepository;
    private MessageInboxRepository inboxRepository;
    private ReceiptValidationService validation;
    private OutboxService outbox;
    private TradeDateAssignmentService assignment;
    private RecordingTransactionManager txManager;
    private ReceiptProcessingService service;

    @BeforeEach
    void setUp() {
        orderRepository = mock(InboundOrderRepository.class);
        historyRepository = mock(OrderStatusHistoryRepository.class);
        inboxRepository = mock(MessageInboxRepository.class);
        validation = mock(ReceiptValidationService.class);
        outbox = mock(OutboxService.class);
        assignment = mock(TradeDateAssignmentService.class);
        when(assignment.assign(any())).thenAnswer(i -> ((InboundOrderMaster) i.getArgument(0)).tradeDate());
        txManager = new RecordingTransactionManager();
        service = new ReceiptProcessingService(orderRepository, historyRepository, inboxRepository, validation, outbox, assignment, txManager.template());
    }

    private InboundOrderMaster order(String ref, String status) {
        return new InboundOrderMaster(ref, "MSG1", "B1", "P01", "ACC1", "SEC1", DATE, LocalDateTime.now(), status);
    }

    private void given(InboundOrderMaster m, ValidationResult result) {
        when(orderRepository.lockMaster(m.referenceId())).thenReturn(Optional.of(m));
        when(orderRepository.toView(m)).thenReturn(new InboundOrderView(m, null, null, null));
        when(validation.validate(any())).thenReturn(result);
    }

    private static ValidationResult failure(RuleCode code, String reason) {
        ValidationResult r = new ValidationResult();
        r.reject(code, reason);
        return r;
    }

    @Test
    void validOrder_walksReceivedValidatedWaitingForNav_andStoresAck() {
        InboundOrderMaster m = order("R1", "RECEIVED");
        given(m, new ValidationResult());

        assertThat(service.processOrder("R1")).isEqualTo(ReceiptProcessingService.Outcome.VALIDATED);

        InOrder order = inOrder(historyRepository, orderRepository);
        order.verify(historyRepository).append(eq("R1"), eq("RECEIVED"), anyString());
        order.verify(orderRepository).updateStatus("R1", "VALIDATED");
        order.verify(historyRepository).append(eq("R1"), eq("VALIDATED"), anyString());
        order.verify(orderRepository).updateStatus("R1", "WAITING_FOR_NAV");
        order.verify(historyRepository).append(eq("R1"), eq("WAITING_FOR_NAV"), anyString());
        verify(outbox).recordAck(m);
        verify(outbox, never()).recordRejection(any(), anyString(), any(), anyString());
        assertThat(txManager.committed).isEqualTo(1);
    }

    @Test
    void invalidOrder_isRejectedWithCodeInHistoryAndRejectionEvent_noAck() {
        InboundOrderMaster m = order("R1", "RECEIVED");
        given(m, failure(RuleCode.FC_MIN_INV, "Purchase amount below minimum investment"));

        assertThat(service.processOrder("R1")).isEqualTo(ReceiptProcessingService.Outcome.REJECTED);

        verify(orderRepository).updateStatus("R1", "REJECTED");
        verify(historyRepository).append("R1", "REJECTED", "FC_MIN_INV: Purchase amount below minimum investment");
        verify(outbox).recordRejection(m, "RECEIPT", RuleCode.FC_MIN_INV, "Purchase amount below minimum investment");
        verify(outbox, never()).recordAck(any());
    }

    @Test
    void alreadyProcessedOrder_isSkipped_soRerunsAndRedeliveriesAreHarmless() {
        given(order("R1", "WAITING_FOR_NAV"), new ValidationResult());

        assertThat(service.processOrder("R1")).isEqualTo(ReceiptProcessingService.Outcome.SKIPPED);

        verify(historyRepository, never()).append(anyString(), anyString(), anyString());
        verify(outbox, never()).recordAck(any());
    }

    @Test
    void processTradeDate_marksInboxProcessedWhenNoOrderIsLeftReceived() {
        InboundOrderMaster m = order("R1", "RECEIVED");
        when(orderRepository.findByTradeDateAndStatus(DATE, "RECEIVED")).thenReturn(List.of(m));
        when(orderRepository.countByMessageAndStatus("MSG1", "RECEIVED")).thenReturn(0);
        given(m, new ValidationResult());

        PhaseResult result = service.processTradeDate(DATE);

        assertThat(result.status()).isEqualTo(PhaseResult.COMPLETED);
        assertThat(result.counts()).containsEntry("validated", 1);
        InOrder order = inOrder(inboxRepository);
        order.verify(inboxRepository).updateStatus("MSG1", "PROCESSING");
        order.verify(inboxRepository).updateStatus("MSG1", "PROCESSED");
    }

    @Test
    void processTradeDate_leavesInboxProcessingWhileOtherOrdersOfTheMessageAreStillReceived() {
        InboundOrderMaster m = order("R1", "RECEIVED");
        when(orderRepository.findByTradeDateAndStatus(DATE, "RECEIVED")).thenReturn(List.of(m));
        when(orderRepository.countByMessageAndStatus("MSG1", "RECEIVED")).thenReturn(2);
        given(m, new ValidationResult());

        service.processTradeDate(DATE);

        verify(inboxRepository, never()).updateStatus("MSG1", "PROCESSED");
        verify(inboxRepository, never()).updateStatus("MSG1", "FAILED");
    }

    @Test
    void technicalFailure_rollsBackThatOrder_marksInboxFailed_andOtherOrdersStillProcess() {
        InboundOrderMaster bad = order("R1", "RECEIVED");
        InboundOrderMaster good = order("R2", "RECEIVED");
        when(orderRepository.findByTradeDateAndStatus(DATE, "RECEIVED")).thenReturn(List.of(bad, good));
        when(orderRepository.lockMaster("R1")).thenThrow(new IllegalStateException("connection lost"));
        given(good, new ValidationResult());

        PhaseResult result = service.processTradeDate(DATE);

        assertThat(result.status()).isEqualTo(PhaseResult.PARTIAL);
        assertThat(result.counts()).containsEntry("validated", 1).containsEntry("failed", 1);
        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isEqualTo(1);
        verify(outbox).recordAck(good);
        verify(inboxRepository).updateStatus("MSG1", "FAILED");
    }

    @Test
    void failureInsideTheTransaction_rollsBackHistoryAndStatusTogether() {
        InboundOrderMaster m = order("R1", "RECEIVED");
        given(m, new ValidationResult());
        org.mockito.Mockito.doThrow(new IllegalStateException("outbox insert failed")).when(outbox).recordAck(m);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.processOrder("R1")).isInstanceOf(IllegalStateException.class);

        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isZero();
    }
}
