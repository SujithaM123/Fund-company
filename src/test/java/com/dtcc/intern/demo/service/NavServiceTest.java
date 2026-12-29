package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.entity.Nav;
import com.dtcc.intern.demo.entity.Security;
import com.dtcc.intern.demo.repository.MasterDataRepository;
import com.dtcc.intern.demo.repository.NavRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NavServiceTest {

    /** Initial NAV by security id, as application.yml configures them (S1/S2/S3 are the test securities). */
    private static final com.dtcc.intern.demo.config.NavBootstrapProperties PRICES = new com.dtcc.intern.demo.config.NavBootstrapProperties(
            new BigDecimal("10"), java.util.Map.of("S1", new BigDecimal("10"), "S2", new BigDecimal("20"), "S3", new BigDecimal("25")));

    private static final LocalDate THURSDAY = LocalDate.of(2026, 12, 17);
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 12, 16);

    private NavRepository navRepository;
    private MasterDataRepository masterData;
    private NavService service;

    @BeforeEach
    void setUp() {
        navRepository = mock(NavRepository.class);
        masterData = mock(MasterDataRepository.class);
        service = new NavService(navRepository, masterData, new BigDecimal("0.10"), PRICES);
        when(masterData.findAllActiveSecurities()).thenReturn(List.of(sec("S1"), sec("S2"), sec("S3")));
        when(navRepository.insertIfAbsent(anyString(), any(), any())).thenReturn(true);
    }

    private static Security sec(String id) {
        return new Security(id, id, "FF1", "USD", BigDecimal.ZERO, true);
    }

    private void previousNav(String id, String value) {
        when(navRepository.findNav(id, WEDNESDAY)).thenReturn(Optional.of(new Nav(id, WEDNESDAY, new BigDecimal(value))));
    }

    @Test
    void tradingCalendar_isWeekdaysOnly() {
        assertThat(NavService.isTradingDay(LocalDate.of(2026, 12, 19))).isFalse();   // Saturday
        assertThat(NavService.isTradingDay(LocalDate.of(2026, 12, 20))).isFalse();   // Sunday
        assertThat(NavService.isTradingDay(THURSDAY)).isTrue();
        assertThat(NavService.previousTradingDay(LocalDate.of(2026, 12, 21))).isEqualTo(LocalDate.of(2026, 12, 18)); // Monday -> Friday
        assertThat(NavService.previousTradingDay(THURSDAY)).isEqualTo(WEDNESDAY);
    }

    @Test
    void zeroFluctuation_repeatsThePreviousNav() {
        previousNav("S1", "10"); previousNav("S2", "20"); previousNav("S3", "25");

        PhaseResult result = service.generateNav(THURSDAY, BigDecimal.ZERO, null);

        assertThat(result.counts()).containsEntry("generated", 3);
        verify(navRepository).insertIfAbsent(eq("S1"), eq(THURSDAY), argEq("10"));
        verify(navRepository).insertIfAbsent(eq("S2"), eq(THURSDAY), argEq("20"));
        verify(navRepository).insertIfAbsent(eq("S3"), eq(THURSDAY), argEq("25"));
    }

    @Test
    void seededFluctuation_isRepeatableAndFollowsPreviousTimesOnePlusChange() {
        previousNav("S1", "10"); previousNav("S2", "20"); previousNav("S3", "25");
        service.generateNav(THURSDAY, new BigDecimal("0.10"), 42L);

        Random replay = new Random(42L);
        for (String[] idAndPrev : new String[][]{{"S1", "10"}, {"S2", "20"}, {"S3", "25"}}) {
            BigDecimal factor = BigDecimal.ONE.add(new BigDecimal("0.10").multiply(BigDecimal.valueOf(replay.nextDouble() * 2.0 - 1.0)));
            BigDecimal expected = new BigDecimal(idAndPrev[1]).multiply(factor).setScale(6, java.math.RoundingMode.HALF_UP);
            ArgumentCaptor<BigDecimal> captor = ArgumentCaptor.forClass(BigDecimal.class);
            verify(navRepository).insertIfAbsent(eq(idAndPrev[0]), eq(THURSDAY), captor.capture());
            assertThat(captor.getValue()).isEqualByComparingTo(expected);
            assertThat(captor.getValue().scale()).isEqualTo(6);
        }
    }

    @Test
    void generatedNav_staysWithinTheConfiguredRange() {
        previousNav("S1", "100"); previousNav("S2", "100"); previousNav("S3", "100");
        for (long seed = 1; seed <= 50; seed++) {
            org.mockito.Mockito.clearInvocations(navRepository);
            service.generateNav(THURSDAY, new BigDecimal("0.10"), seed);
            ArgumentCaptor<BigDecimal> captor = ArgumentCaptor.forClass(BigDecimal.class);
            verify(navRepository, times(3)).insertIfAbsent(anyString(), eq(THURSDAY), captor.capture());
            assertThat(captor.getAllValues()).allSatisfy(v -> assertThat(v).isBetween(new BigDecimal("90"), new BigDecimal("110")));
        }
    }

    @Test
    void existingNav_isNeverOverwritten() {
        when(navRepository.findNav("S1", THURSDAY)).thenReturn(Optional.of(new Nav("S1", THURSDAY, new BigDecimal("11"))));
        previousNav("S2", "20"); previousNav("S3", "25");

        PhaseResult result = service.generateNav(THURSDAY, BigDecimal.ZERO, null);

        assertThat(result.counts()).containsEntry("generated", 2).containsEntry("alreadyExisting", 1);
        verify(navRepository, never()).insertIfAbsent(eq("S1"), any(), any());
    }

    @Test
    void concurrentInsertLoser_countsAsAlreadyExisting() {
        previousNav("S1", "10"); previousNav("S2", "20"); previousNav("S3", "25");
        when(navRepository.insertIfAbsent(eq("S2"), any(), any())).thenReturn(false);

        PhaseResult result = service.generateNav(THURSDAY, BigDecimal.ZERO, null);

        assertThat(result.counts()).containsEntry("generated", 2).containsEntry("alreadyExisting", 1);
    }

    @Test
    void missingPreviousNav_skipsThatSecurityReportsReasonAndContinues() {
        previousNav("S1", "10"); previousNav("S3", "25");     // S2 has none

        PhaseResult result = service.generateNav(THURSDAY, BigDecimal.ZERO, null);

        assertThat(result.counts()).containsEntry("generated", 2).containsEntry("skippedMissingPreviousNav", 1);
        assertThat(result.messages()).anyMatch(m -> m.contains("S2") && m.contains("2026-12-16"));
        verify(navRepository, never()).insertIfAbsent(eq("S2"), any(), any());
        verify(navRepository).insertIfAbsent(eq("S3"), eq(THURSDAY), any());
    }

    @Test
    void weekendDate_isRejected() {
        assertThatThrownBy(() -> service.generateNav(LocalDate.of(2026, 12, 19), null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not a trading day");
    }

    @Test
    void invalidFluctuation_isRejected() {
        assertThatThrownBy(() -> service.generateNav(THURSDAY, new BigDecimal("1.5"), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.generateNav(THURSDAY, new BigDecimal("-0.1"), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void bootstrap_createsDemoPricesForPreviousTradingDayOnly_andNeverOverwrites() {
        when(navRepository.insertIfAbsent(eq("S3"), any(), any())).thenReturn(false);   // already present

        PhaseResult result = service.bootstrapPreviousDay(THURSDAY);

        assertThat(result.counts()).containsEntry("created", 2).containsEntry("alreadyExisting", 1);
        verify(navRepository).insertIfAbsent(eq("S1"), eq(WEDNESDAY), argEq("10"));
        verify(navRepository).insertIfAbsent(eq("S2"), eq(WEDNESDAY), argEq("20"));
        verify(navRepository).insertIfAbsent(eq("S3"), eq(WEDNESDAY), argEq("25"));
    }

    @Test
    void defaultFluctuationComesFromConfiguration() {
        NavService zero = new NavService(navRepository, masterData, BigDecimal.ZERO, PRICES);
        previousNav("S1", "10"); previousNav("S2", "20"); previousNav("S3", "25");
        zero.generateNav(THURSDAY, null, 7L);
        verify(navRepository).insertIfAbsent(eq("S1"), eq(THURSDAY), argEq("10"));
    }

    private static BigDecimal argEq(String value) {
        return org.mockito.ArgumentMatchers.argThat(actual -> actual != null && actual.compareTo(new BigDecimal(value)) == 0);
    }
}
