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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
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
        service = service(Instant.parse("2027-01-02T00:00:00Z"));
        when(masterData.findAllSecurities()).thenReturn(List.of(security("S1"), security("S2")));
        for (String s : List.of("S1", "S2")) {
            when(confirmed.sumBuyUnits(s, DATE)).thenReturn(BigDecimal.ZERO);
            when(confirmed.sumSellUnits(s, DATE)).thenReturn(BigDecimal.ZERO);
            when(positions.sumCurrentUnitsBySecurity(s)).thenReturn(BigDecimal.ZERO);
        }
    }

    private static final TradingCalendarService CALENDAR = TradingCalendarService.of("IN",
            Set.of(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 28)), ZoneId.of("Asia/Kolkata"), LocalTime.of(16, 0));

    private PositionService service(Instant now) {
        return new PositionService(orders, confirmed, positions, masterData, txManager.template(), CALENDAR, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void openingComesFromThePreviousTradingDay_skippingWeekendsAndHolidays() {
        LocalDate tuesday = LocalDate.of(2026, 12, 29);                  // Fri 25 and Mon 28 are holidays
        LocalDate thursday = LocalDate.of(2026, 12, 24);
        for (String s : List.of("S1", "S2")) {
            when(confirmed.sumBuyUnits(s, tuesday)).thenReturn(d("10"));
            when(confirmed.sumSellUnits(s, tuesday)).thenReturn(d("4"));
            when(positions.findDailyPosition(s, thursday)).thenReturn(Optional.of(
                    new DailyPosition(s, thursday, d("100"), BigDecimal.ZERO, BigDecimal.ZERO, d("100"), LocalDateTime.now())));
            when(positions.sumCurrentUnitsBySecurity(s)).thenReturn(d("106"));
        }

        service.generateDailyPositions(tuesday);

        verify(positions).upsertDailyPosition(eq("S1"), eq(tuesday), argEq("100"), argEq("10"), argEq("4"), argEq("106"));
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

        PhaseResult result = service.generateDailyPositions(DATE);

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

        service.generateDailyPositions(monday);

        verify(positions).upsertDailyPosition(eq("S1"), eq(monday), argEq("5"), argEq("0"), argEq("0"), argEq("5"));
    }


    @Test
    void blockedUntilTheTradingDaysCutoffHasPassed() {
        // 15:59 IST on the trade date is still open; 16:00 IST closes it
        LocalDate open = LocalDate.of(2026, 12, 17);
        PositionService early = service(Instant.parse("2026-12-17T10:29:00Z"));      // 15:59 IST
        assertThatThrownBy(() -> early.generateDailyPositions(open)).isInstanceOf(PhaseBlockedException.class).hasMessageContaining("cutoff");
        verify(positions, never()).upsertDailyPosition(anyString(), any(), any(), any(), any(), any());

        previousClosing("S1", "0"); previousClosing("S2", "0");
        service(Instant.parse("2026-12-17T10:30:00Z")).generateDailyPositions(open);  // 16:00 IST
        verify(positions).upsertDailyPosition(eq("S1"), eq(open), any(), any(), any(), any());
    }

    @Test
    void weekendsAndHolidaysNeverGetDailyPositions() {
        assertThatThrownBy(() -> service.generateDailyPositions(LocalDate.of(2026, 12, 19))).isInstanceOf(IllegalArgumentException.class);   // Saturday
        assertThatThrownBy(() -> service.generateDailyPositions(LocalDate.of(2026, 12, 20))).isInstanceOf(IllegalArgumentException.class);   // Sunday
        assertThatThrownBy(() -> service.generateDailyPositions(LocalDate.of(2026, 12, 25))).isInstanceOf(IllegalArgumentException.class);   // holiday
        verify(positions, never()).upsertDailyPosition(anyString(), any(), any(), any(), any(), any());
    }
    @Test
    void blockedWhileAnyOrderOfTheDateIsNotTerminal() {
        when(orders.countNonTerminalForDate(DATE)).thenReturn(1);
        assertThatThrownBy(() -> service.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class);
        verify(positions, never()).upsertDailyPosition(anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void blockedWhileEarlierDatesAreUnresolved() {
        when(orders.countUnresolvedBefore(DATE)).thenReturn(3);
        assertThatThrownBy(() -> service.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class);
    }

    @Test
    void closingThatDisagreesWithPositionMasterIsRefusedAndNothingIsStored() {
        previousClosing("S1", "650"); previousClosing("S2", "0");
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("700"));     // master says 700, daily would say 650

        assertThatThrownBy(() -> service.generateDailyPositions(DATE))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("does not match");
        assertThat(txManager.rolledBack).isEqualTo(1);
        assertThat(txManager.committed).isZero();
    }

    @Test
    void missingBaseline_isAcceptedOnlyWhenOpeningIsVerifiablyZero() {
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        // holdings 0, no trades -> implied opening zero -> accepted
        service.generateDailyPositions(DATE);
        verify(positions).upsertDailyPosition(eq("S1"), eq(DATE), argEq("0"), argEq("0"), argEq("0"), argEq("0"));
    }

    @Test
    void missingBaseline_withNonZeroImpliedOpening_asksForABaseline() {
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("40"));
        assertThatThrownBy(() -> service.generateDailyPositions(DATE))
                .isInstanceOf(PhaseBlockedException.class).hasMessageContaining("baseline");
    }

    @Test
    void historicalDate_withLaterConfirmedTrades_doesNotUseCurrentHoldingsToReconstructIt() {
        previousClosing("S1", "650"); previousClosing("S2", "0");
        when(confirmed.existsConfirmedAfter(DATE)).thenReturn(true);
        when(positions.sumCurrentUnitsBySecurity("S1")).thenReturn(d("9999"));    // later trades changed holdings

        service.generateDailyPositions(DATE);                                // no cross-check against current holdings

        verify(positions).upsertDailyPosition(eq("S1"), eq(DATE), argEq("650"), argEq("0"), argEq("0"), argEq("650"));
    }

    @Test
    void historicalDate_withoutBaseline_isBlockedWhenLaterTradesExist() {
        when(confirmed.existsConfirmedAfter(DATE)).thenReturn(true);
        when(positions.findDailyPosition(anyString(), eq(PREVIOUS))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class);
    }

    @Test
    void repeatedGeneration_upsertsTheSameRowsInsteadOfAddingMore() {
        previousClosing("S1", "0"); previousClosing("S2", "0");
        service.generateDailyPositions(DATE);
        service.generateDailyPositions(DATE);
        verify(positions, org.mockito.Mockito.times(2)).upsertDailyPosition(eq("S1"), eq(DATE), any(), any(), any(), any());
    }

    private static BigDecimal argEq(String value) {
        return org.mockito.ArgumentMatchers.argThat(actual -> actual != null && actual.compareTo(new BigDecimal(value)) == 0);
    }
}
