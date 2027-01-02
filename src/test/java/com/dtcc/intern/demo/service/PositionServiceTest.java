package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.RecordingTransactionManager;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.entity.DailyPosition;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.repository.ConfirmedOrderRepository;
import com.dtcc.intern.demo.repository.InboundOrderRepository;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.PositionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PositionServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);
    private static final LocalDate PREVIOUS = LocalDate.of(2026, 12, 16);

    private InboundOrderRepository orders;
    private ConfirmedOrderRepository confirmed;
    private PositionRepository positions;
    private MasterDataRepository masterData;
    private RecordingTransactionManager txManager;
    private PositionService service;

    @BeforeEach
    void setUp() {
        orders = mock(InboundOrderRepository.class);
        confirmed = mock(ConfirmedOrderRepository.class);
        positions = mock(PositionRepository.class);
        masterData = mock(MasterDataRepository.class);
        txManager = new RecordingTransactionManager();
        service = new PositionService(orders, confirmed, positions, masterData, txManager.template(), List.of());
        when(masterData.findAllSecurities()).thenReturn(List.of(security("S1"), security("S2")));
        for (String s : List.of("S1", "S2")) {
            when(confirmed.sumBuyUnits(s, DATE)).thenReturn(BigDecimal.ZERO);
            when(confirmed.sumSellUnits(s, DATE)).thenReturn(BigDecimal.ZERO);
            when(positions.sumCurrentUnitsBySecurity(s)).thenReturn(BigDecimal.ZERO);
        }
    }

    private static Security security(String id) {
        return new Security(id, id, "FF1", "USD", BigDecimal.ZERO, true);
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private void previousClosing(String sec, String closing) {
        when(positions.findDailyPosition(sec, PREVIOUS)).thenReturn(Optional.of(
                new DailyPosition(sec, PREVIOUS, d(closing), BigDecimal.ZERO, BigDecimal.ZERO, d(closing), LocalDateTime.now())));
    }

    @Test
    void closingEqualsOpeningPlusBuyMinusSell_includingExchangeLegs() {
        // S1: opening 650, purchases+exchange-in 1000, redemptions+exchange-out 150 -> 1500 (acceptance scenario)
        previousClosing("S1", "650");
        when(confirmed.sumBuyUnits("S1", DATE)).thenReturn(d("1000"));
        when(confirmed.sumSellUnits("S1", DATE)).thenReturn(d("150"));
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("1500"));
        // S2: opening 200, exchange-in 30, sell 75.5 -> 154.5
        previousClosing("S2", "200");
        when(confirmed.sumBuyUnits("S2", DATE)).thenReturn(d("30"));
        when(confirmed.sumSellUnits("S2", DATE)).thenReturn(d("75.5"));
        when(positions.sumCurrentUnitsBySecurity("S2")).thenReturn(d("154.5"));

        PhaseResult result = service.generateDailyPositions(DATE, true);

        assertThat(result.counts()).containsEntry("generated", 2);
        verify(positions).upsertDailyPosition(eq("S1"), eq(DATE), argEq("650"), argEq("1000"), argEq("150"), argEq("1500"));
        verify(positions).upsertDailyPosition(eq("S2"), eq(DATE), argEq("200"), argEq("30"), argEq("75.5"), argEq("154.5"));
        assertThat(txManager.committed).isEqualTo(1);
    }

    @Test
    void openingComesFromThePreviousTradingDayNotCalendarDay() {
        LocalDate monday = LocalDate.of(2026, 12, 21);
        LocalDate friday = LocalDate.of(2026, 12, 18);
        when(confirmed.sumBuyUnits(anyString(), eq(monday))).thenReturn(BigDecimal.ZERO);
        when(confirmed.sumSellUnits(anyString(), eq(monday))).thenReturn(BigDecimal.ZERO);
        for (String s : List.of("S1", "S2")) {
            when(positions.findDailyPosition(s, friday)).thenReturn(Optional.of(
                    new DailyPosition(s, friday, d("5"), BigDecimal.ZERO, BigDecimal.ZERO, d("5"), LocalDateTime.now())));
            when(positions.sumCurrentUnitsBySecurity(s)).thenReturn(d("5"));
        }

        service.generateDailyPositions(monday, true);

        verify(positions).upsertDailyPosition(eq("S1"), eq(monday), argEq("5"), argEq("0"), argEq("0"), argEq("5"));
    }

    @Test
    void blockedUntilInputCompletenessIsConfirmedForThatDate() {
        assertThatThrownBy(() -> service.generateDailyPositions(DATE, false))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("completeness");
        verify(positions, never()).upsertDailyPosition(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void completenessCanComeFromConfigurationForOneSpecificDateOnly() {
        PositionService configured = new PositionService(orders, confirmed, positions, masterData, txManager.template(), List.of("2026-12-17"));
        previousClosing("S1", "0"); previousClosing("S2", "0");
        configured.generateDailyPositions(DATE, false);
        assertThatThrownBy(() -> configured.generateDailyPositions(LocalDate.of(2026, 12, 18), false)).isInstanceOf(PhaseBlockedException.class);
    }

    @Test
    void blockedWhileAnyOrderOfTheDateIsNotTerminal() {
        when(orders.countNonTerminalForDate(DATE)).thenReturn(1);
        assertThatThrownBy(() -> service.generateDailyPositions(DATE, true)).isInstanceOf(PhaseBlockedException.class);
        verify(positions, never()).upsertDailyPosition(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void blockedWhileEarlierDatesAreUnresolved() {
        when(orders.countUnresolvedBefore(DATE)).thenReturn(3);
        assertThatThrownBy(() -> service.generateDailyPositions(DATE, true)).isInstanceOf(PhaseBlockedException.class);
    }

    @Test
    void closingThatDisagreesWithPositionMasterIsRefusedAndNothingIsStored() {
        previousClosing("S1", "650"); previousClosing("S2", "0");
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("700"));     // master says 700, daily would say 650

        assertThatThrownBy(() -> service.generateDailyPositions(DATE, true))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("does not match");
        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isZero();
    }

    @Test
    void missingBaseline_isAcceptedOnlyWhenOpeningIsVerifiablyZero() {
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        // holdings 0, no trades -> implied opening zero -> accepted
        service.generateDailyPositions(DATE, true);
        verify(positions).upsertDailyPosition(eq("S1"), eq(DATE), argEq("0"), argEq("0"), argEq("0"), argEq("0"));
    }

    @Test
    void missingBaseline_withNonZeroImpliedOpening_asksForABaseline() {
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("40"));
        assertThatThrownBy(() -> service.generateDailyPositions(DATE, true))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("baseline");
    }

    @Test
    void historicalDate_withLaterConfirmedTrades_doesNotUseCurrentHoldingsToReconstructIt() {
        previousClosing("S1", "650"); previousClosing("S2", "0");
        when(confirmed.existsConfirmedAfter(DATE)).thenReturn(true);
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("9999"));    // later trades changed holdings

        service.generateDailyPositions(DATE, true);                                // no cross-check against current holdings

        verify(positions).upsertDailyPosition(eq("S1"), eq(DATE), argEq("650"), argEq("0"), argEq("0"), argEq("650"));
    }

    @Test
    void historicalDate_withoutBaseline_isBlockedWhenLaterTradesExist() {
        when(confirmed.existsConfirmedAfter(DATE)).thenReturn(true);
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.generateDailyPositions(DATE, true)).isInstanceOf(PhaseBlockedException.class);
    }

    @Test
    void repeatedGeneration_upsertsTheSameRowsInsteadOfAddingMore() {
        previousClosing("S1", "0"); previousClosing("S2", "0");
        service.generateDailyPositions(DATE, true);
        service.generateDailyPositions(DATE, true);
        verify(positions, org.mockito.Mockito.times(2)).upsertDailyPosition(eq("S1"), eq(DATE), any(), any(), any(), any());
    }

    private static BigDecimal argEq(String value) {
        return org.mockito.ArgumentMatchers.argThat(actual -> actual != null && actual.compareTo(new BigDecimal(value)) == 0);
    }
}
