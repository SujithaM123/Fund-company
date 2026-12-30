package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.RecordingTransactionManager;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.entity.ConfirmedOrderMaster;
import com.dtcc.intern.demo.entity.DistributorAccount;
import com.dtcc.intern.demo.entity.InboundOrderAmountChild;
import com.dtcc.intern.demo.entity.InboundOrderExchangeChild;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.InboundOrderSharesChild;
import com.dtcc.intern.demo.entity.Nav;
import com.dtcc.intern.demo.entity.PositionMaster;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.exception.RuleCode;
import com.dtcc.intern.demo.dto.InboundOrderView;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.OrderStatusHistoryRepository;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Orchestration tests for ExecutionService with real Drools rules and real pricing but mocked
 * repositories and a recording transaction manager. They prove what is written (or not) and
 * whether the transaction commits or rolls back; true PostgreSQL locking is covered by the
 * PostgreSQL integration tests.
 */
class ExecutionServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);
    private static final String ACC = "ACC0122";
    private static final String SEC_A = "SEC_A";
    private static final String SEC_B = "SEC_B";

    private static RuleEngineService rules;

    private InboundOrderRepository orderRepository;
    private OrderStatusHistoryRepository historyRepository;
    private NavService navService;
    private MasterDataRepository masterData;
    private PositionRepository positionRepository;
    private ConfirmedOrderRepository confirmedRepository;
    private OutboxService outbox;
    private RecordingTransactionManager txManager;
    private ExecutionService service;

    @BeforeAll
    static void startRules() {
        rules = new RuleEngineService();
    }

    @BeforeEach
    void setUp() {
        orderRepository = mock(InboundOrderRepository.class);
        historyRepository = mock(OrderStatusHistoryRepository.class);
        navService = mock(NavService.class);
        masterData = mock(MasterDataRepository.class);
        positionRepository = mock(PositionRepository.class);
        confirmedRepository = mock(ConfirmedOrderRepository.class);
        outbox = mock(OutboxService.class);
        txManager = new RecordingTransactionManager();
        service = new ExecutionService(orderRepository, historyRepository, navService, masterData, positionRepository,
                confirmedRepository, new PricingService(), rules, outbox, txManager.template());

        when(masterData.findDistributorAccount(ACC)).thenReturn(Optional.of(new DistributorAccount(ACC, "n", "1", "O", true)));
        when(masterData.findSecurity(SEC_A)).thenReturn(Optional.of(security(SEC_A, "FF1", "1000")));
        when(masterData.findSecurity(SEC_B)).thenReturn(Optional.of(security(SEC_B, "FF1", "500")));
        when(confirmedRepository.findConfirmedMaster(anyString())).thenAnswer(inv -> Optional.of(
                new ConfirmedOrderMaster(inv.getArgument(0), "X", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, LocalDateTime.now())));
    }

    private static Security security(String id, String family, String min) {
        return new Security(id, id, family, "USD", new BigDecimal(min), true);
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private InboundOrderMaster order(String ref, String type, String sec, String status) {
        return new InboundOrderMaster(ref, "MSG1", "B1", type, ACC, sec, DATE, LocalDateTime.of(2026, 12, 17, 10, 0), status);
    }

    private void givenOrder(InboundOrderMaster m, InboundOrderAmountChild a, InboundOrderSharesChild s, InboundOrderExchangeChild e) {
        when(orderRepository.lockMaster(m.referenceId())).thenReturn(Optional.of(m));
        when(orderRepository.toView(m)).thenReturn(new InboundOrderView(m, a, s, e));
    }

    private void givenNav(String sec, String value) {
        when(navService.findNav(sec, DATE)).thenReturn(Optional.of(new Nav(sec, DATE, d(value))));
    }

    private void givenHolding(String sec, String units) {
        when(positionRepository.findPositionForUpdate(ACC, sec))
                .thenReturn(Optional.of(new PositionMaster("P", ACC, sec, d(units), LocalDateTime.now())));
    }

    private void assertNothingWritten() {
        verify(positionRepository, never()).applyDelta(anyString(), anyString(), any());
        verify(confirmedRepository, never()).insertConfirmedMaster(anyString(), anyString(), any(), any(), any());
    }

    // ------------------------------------------------------------------ P01

    @Test
    void purchase_isConfirmedAndCreditsUnits() {
        givenOrder(order("R1", "P01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("10000"), "USD"), null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "500");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);

        verify(confirmedRepository).insertConfirmedMaster(eq("R1"), eq("P01"), eq(d("10")), argEq("1000"), argEq("10000"));
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("1000"));
        InOrder order = inOrder(orderRepository, historyRepository);
        order.verify(orderRepository).updateStatus("R1", "PRICED");
        order.verify(historyRepository).append(eq("R1"), eq("PRICED"), anyString());
        order.verify(orderRepository).updateStatus("R1", "CONFIRMED");
        order.verify(historyRepository).append(eq("R1"), eq("CONFIRMED"), anyString());
        verify(outbox).recordConfirmation(any(), any(), eq(null), eq(null));
        assertThat(txManager.committed).isEqualTo(1);
        assertThat(txManager.rolledBack).isZero();
    }

    @Test
    void purchase_toNewPosition_creditsWithoutExistingRow() {
        givenOrder(order("R1", "P01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        givenNav(SEC_A, "25");
        when(positionRepository.findPositionForUpdate(ACC, SEC_A)).thenReturn(Optional.empty());

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("200"));
    }

    // ------------------------------------------------------------------ R01 / R02 / R03

    @Test
    void redemptionByAmount_debitsUnits() {
        givenOrder(order("R1", "R01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("1200"), "USD"), null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "150");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("-120"));
        verify(confirmedRepository).insertConfirmedMaster(eq("R1"), eq("R01"), any(), argEq("120"), argEq("1200"));
    }

    @Test
    void redemptionByAmount_insufficientValueAfterNavDecline_isRejectedWithoutChangingHoldings() {
        givenOrder(order("R1", "R01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("1200"), "USD"), null, null);
        givenNav(SEC_A, "5");              // 150 units x 5 = 750 < 1200
        givenHolding(SEC_A, "150");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);

        assertNothingWritten();
        verify(orderRepository).updateStatus("R1", "REJECTED");
        ArgumentCaptor<String> remarks = ArgumentCaptor.forClass(String.class);
        verify(historyRepository).append(eq("R1"), eq("REJECTED"), remarks.capture());
        assertThat(remarks.getValue()).startsWith(RuleCode.FC_VALUE_ACTUAL.name());
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_VALUE_ACTUAL), anyString());
        verify(outbox, never()).recordConfirmation(any(), any(), any(), any());
        assertThat(txManager.committed).isEqualTo(1);   // the rejection itself is committed
    }

    @Test
    void redemptionByShares_debitsAndPricesAmount() {
        givenOrder(order("R1", "R02", SEC_A, "WAITING_FOR_NAV"), null, new InboundOrderSharesChild("R1", d("75.5")), null);
        givenNav(SEC_A, "20");
        givenHolding(SEC_A, "200");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("-75.5"));
        verify(confirmedRepository).insertConfirmedMaster(eq("R1"), eq("R02"), any(), argEq("75.5"), argEq("1510"));
    }

    @Test
    void redemptionByShares_exceedingHoldings_isRejected() {
        givenOrder(order("R1", "R02", SEC_A, "WAITING_FOR_NAV"), null, new InboundOrderSharesChild("R1", d("250")), null);
        givenNav(SEC_A, "20");
        givenHolding(SEC_A, "200");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);
        assertNothingWritten();
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_SHARES_ACTUAL), anyString());
    }

    @Test
    void fullLiquidation_redeemsAllHoldings() {
        givenOrder(order("R1", "R03", SEC_A, "WAITING_FOR_NAV"), null, null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "30");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("-30"));
        verify(confirmedRepository).insertConfirmedMaster(eq("R1"), eq("R03"), any(), argEq("30"), argEq("300"));
    }

    @Test
    void fullLiquidation_withZeroHoldings_isRejected() {
        givenOrder(order("R1", "R03", SEC_A, "WAITING_FOR_NAV"), null, null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "0");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);
        assertNothingWritten();
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_SHARES_ACTUAL), anyString());
    }

    @Test
    void fullLiquidation_withNoPositionRow_isRejected() {
        givenOrder(order("R1", "R03", SEC_A, "WAITING_FOR_NAV"), null, null, null);
        givenNav(SEC_A, "10");
        when(positionRepository.findPositionForUpdate(ACC, SEC_A)).thenReturn(Optional.empty());

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);
        assertNothingWritten();
    }

    // ------------------------------------------------------------------ E01

    private void givenExchange(String shares, String srcNav, String dstNav, String srcHolding) {
        givenOrder(order("R1", "E01", SEC_A, "WAITING_FOR_NAV"), null, null, new InboundOrderExchangeChild("R1", SEC_B, d(shares)));
        givenNav(SEC_A, srcNav);
        givenNav(SEC_B, dstNav);
        givenHolding(SEC_A, srcHolding);
        when(positionRepository.findPositionForUpdate(ACC, SEC_B)).thenReturn(Optional.empty());
    }

    @Test
    void exchange_success_debitsSourceCreditsDestinationAndStoresBothLegs() {
        givenExchange("60", "10", "20", "100");

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);

        verify(confirmedRepository).insertConfirmedMaster(eq("R1"), eq("E01"), any(), argEq("60"), argEq("600"));
        verify(confirmedRepository).insertConfirmedExchangeChild(eq("R1"), eq(d("20")), argEq("30"));
        InOrder legs = inOrder(positionRepository);
        legs.verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("-60"));
        legs.verify(positionRepository).applyDelta(eq(ACC), eq(SEC_B), argEq("30"));
        verify(outbox).recordConfirmation(any(), any(), any(), eq(SEC_B));
        assertThat(txManager.committed).isEqualTo(1);
    }

    @Test
    void exchange_belowDestinationMinimum_isRejectedAtomicallyWithNoLegApplied() {
        givenExchange("30", "10", "20", "100");     // proceeds 300 < destination minimum 500

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);

        assertNothingWritten();
        verify(confirmedRepository, never()).insertConfirmedExchangeChild(anyString(), any(), any());
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_EX_MIN_ACTUAL), anyString());
    }

    @Test
    void exchange_consumedHoldings_isRejectedWithSharesActualFirst() {
        givenExchange("30", "10", "20", "0");       // acceptance scenario ORD006

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);
        assertNothingWritten();
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_SHARES_ACTUAL), anyString());
    }

    @Test
    void exchange_secondLegFailure_rollsBackTheWholeTransactionAndLeavesOrderRetryable() {
        givenExchange("60", "10", "20", "100");
        org.mockito.Mockito.doThrow(new IllegalStateException("destination credit failed"))
                .when(positionRepository).applyDelta(eq(ACC), eq(SEC_B), any());

        assertThatThrownBy(() -> service.executeOrder("R1")).isInstanceOf(IllegalStateException.class);

        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isZero();     // nothing from this order, source debit included, is committed
        verify(orderRepository, never()).updateStatus("R1", "REJECTED");   // a technical failure is not a rejection
        verify(orderRepository, never()).updateStatus("R1", "CONFIRMED");
        verify(outbox, never()).recordConfirmation(any(), any(), any(), any());
    }

    @Test
    void exchange_locksPositionsInAscendingSecurityOrderEvenWhenDestinationSortsFirst() {
        // source SEC_B, destination SEC_A: SEC_A must be locked and credited first
        givenOrder(order("R1", "E01", SEC_B, "WAITING_FOR_NAV"), null, null, new InboundOrderExchangeChild("R1", SEC_A, d("60")));
        givenNav(SEC_B, "10");
        givenNav(SEC_A, "10");
        givenHolding(SEC_B, "100");
        when(positionRepository.findPositionForUpdate(ACC, SEC_A)).thenReturn(Optional.empty());
        when(masterData.findSecurity(SEC_A)).thenReturn(Optional.of(security(SEC_A, "FF1", "10")));

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.CONFIRMED);

        InOrder locks = inOrder(positionRepository);
        locks.verify(positionRepository).findPositionForUpdate(ACC, SEC_A);
        locks.verify(positionRepository).findPositionForUpdate(ACC, SEC_B);
        locks.verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), any());
        locks.verify(positionRepository).applyDelta(eq(ACC), eq(SEC_B), any());
    }

    // ------------------------------------------------------------------ NAV, duplicates, status

    @Test
    void missingNav_leavesOrderWaitingAndWritesNothing() {
        givenOrder(order("R1", "P01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        when(navService.findNav(SEC_A, DATE)).thenReturn(Optional.empty());

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.WAITING_FOR_NAV);

        assertNothingWritten();
        verify(orderRepository, never()).updateStatus(anyString(), anyString());
        verifyNoInteractions(outbox);
    }

    @Test
    void missingDestinationNav_leavesExchangeWaiting() {
        givenOrder(order("R1", "E01", SEC_A, "WAITING_FOR_NAV"), null, null, new InboundOrderExchangeChild("R1", SEC_B, d("60")));
        givenNav(SEC_A, "10");
        when(navService.findNav(SEC_B, DATE)).thenReturn(Optional.empty());

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.WAITING_FOR_NAV);
        assertNothingWritten();
        verify(orderRepository, never()).updateStatus(anyString(), anyString());
    }

    @Test
    void alreadyConfirmedOrder_isSkippedSoDuplicateExecutionChangesNothing() {
        givenOrder(order("R1", "P01", SEC_A, "CONFIRMED"), new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.SKIPPED);

        assertNothingWritten();
        verifyNoInteractions(navService, historyRepository, outbox);
    }

    @Test
    void rejectedOrder_isNotReExecuted() {
        givenOrder(order("R1", "P01", SEC_A, "REJECTED"), new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.SKIPPED);
        assertNothingWritten();
    }

    @Test
    void accountDeactivatedAfterReceipt_isRejectedAtFinalStage() {
        givenOrder(order("R1", "P01", SEC_A, "WAITING_FOR_NAV"), new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "0");
        when(masterData.findDistributorAccount(ACC)).thenReturn(Optional.of(new DistributorAccount(ACC, "n", "1", "O", false)));

        assertThat(service.executeOrder("R1")).isEqualTo(ExecutionService.Outcome.REJECTED);
        assertNothingWritten();
        verify(outbox).recordRejection(any(), eq("FINAL"), eq(RuleCode.FC_ACC_ACTIVE), anyString());
    }

    // ------------------------------------------------------------------ phase level

    @Test
    void executeTradeDate_oneFailingOrderDoesNotStopTheOthers() {
        InboundOrderMaster bad = order("R1", "P01", SEC_A, "WAITING_FOR_NAV");
        InboundOrderMaster good = order("R2", "P01", SEC_A, "WAITING_FOR_NAV");
        when(orderRepository.findByTradeDateAndStatus(DATE, "WAITING_FOR_NAV")).thenReturn(List.of(bad, good));
        when(orderRepository.lockMaster("R1")).thenThrow(new IllegalStateException("db down"));
        givenOrder(good, new InboundOrderAmountChild("R2", d("5000"), "USD"), null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "0");

        PhaseResult result = service.executeTradeDate(DATE);

        assertThat(result.status()).isEqualTo(PhaseResult.PARTIAL);
        assertThat(result.counts()).containsEntry("confirmed", 1).containsEntry("failed", 1);
        verify(positionRepository).applyDelta(eq(ACC), eq(SEC_A), argEq("500"));
        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isEqualTo(1);
    }

    @Test
    void executeTradeDate_processesOrdersInTheRepositoryOrder() {
        InboundOrderMaster first = order("R1", "P01", SEC_A, "WAITING_FOR_NAV");
        InboundOrderMaster second = order("R2", "P01", SEC_A, "WAITING_FOR_NAV");
        when(orderRepository.findByTradeDateAndStatus(DATE, "WAITING_FOR_NAV")).thenReturn(List.of(first, second));
        givenOrder(first, new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        givenOrder(second, new InboundOrderAmountChild("R2", d("5000"), "USD"), null, null);
        givenNav(SEC_A, "10");
        givenHolding(SEC_A, "0");

        service.executeTradeDate(DATE);

        InOrder order = inOrder(orderRepository);
        order.verify(orderRepository).lockMaster("R1");
        order.verify(orderRepository).lockMaster("R2");
    }

    @Test
    void executeTradeDate_isBlockedWhileAnEarlierDateHasUnresolvedOrders() {
        when(orderRepository.countUnresolvedBefore(DATE)).thenReturn(2);

        assertThatThrownBy(() -> service.executeTradeDate(DATE))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("earlier trade dates");
        verify(orderRepository, never()).findByTradeDateAndStatus(any(), anyString());
    }

    @Test
    void executeTradeDate_withOnlyMissingNav_reportsStillWaiting() {
        InboundOrderMaster m = order("R1", "P01", SEC_A, "WAITING_FOR_NAV");
        when(orderRepository.findByTradeDateAndStatus(DATE, "WAITING_FOR_NAV")).thenReturn(List.of(m));
        givenOrder(m, new InboundOrderAmountChild("R1", d("5000"), "USD"), null, null);
        when(navService.findNav(SEC_A, DATE)).thenReturn(Optional.empty());

        PhaseResult result = service.executeTradeDate(DATE);

        assertThat(result.status()).isEqualTo(PhaseResult.COMPLETED);
        assertThat(result.counts()).containsEntry("stillWaitingForNav", 1).containsEntry("confirmed", 0);
    }

    /** Matches a BigDecimal by numeric value (scale-insensitive). */
    private static BigDecimal argEq(String value) {
        return org.mockito.ArgumentMatchers.argThat(actual -> actual != null && actual.compareTo(new BigDecimal(value)) == 0);
    }
}
