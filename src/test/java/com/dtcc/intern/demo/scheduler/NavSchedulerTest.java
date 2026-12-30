package com.dtcc.intern.demo.scheduler;

import com.dtcc.intern.demo.config.SchedulerConfig;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.service.ExecutionService;
import com.dtcc.intern.demo.service.NavService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class NavSchedulerTest {

    private static ExecutionService EXEC = mock(ExecutionService.class);

    private static NavScheduler schedulerAt(String utcInstant, NavService service) {
        return schedulerAt(utcInstant, "America/New_York", service);
    }

    private static NavScheduler schedulerAt(String utcInstant, String zone, NavService service) {
        Clock clock = Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC);
        return new NavScheduler(service, EXEC, clock, zone);
    }

    private static NavService navServiceReturningCompleted() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenReturn(
                new PhaseResult("NAV", LocalDate.of(2026, 12, 17), PhaseResult.COMPLETED, Map.of("generated", 8), List.of("8 NAV(s) generated")));
        return service;
    }

    @Test
    void generatesNavForTheNewYorkBusinessDate_atFourPmEastern_withDefaultFluctuationAndNoSeed() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-17T21:00:00Z", service).run();          // 16:00 EST
        verify(service).generateNav(LocalDate.of(2026, 12, 17), null, null);
    }

    @org.junit.jupiter.api.BeforeEach
    void freshExecutionMock() {
        EXEC = mock(ExecutionService.class);
        when(EXEC.executeTradeDate(any())).thenReturn(new PhaseResult("EXECUTE", LocalDate.of(2026, 12, 17), PhaseResult.COMPLETED,
                Map.of("confirmed", 5), List.of("5 confirmed")));
    }

    @Test
    void executesTheSameBusinessDate_afterNavGeneration_usingTheExistingServices() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-17T21:00:00Z", service).run();
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(service, EXEC);
        order.verify(service).generateNav(LocalDate.of(2026, 12, 17), null, null);
        order.verify(EXEC).executeTradeDate(LocalDate.of(2026, 12, 17));
        verifyNoMoreInteractions(service, EXEC);
    }

    @Test
    void executionIsSkipped_whenNavGenerationFails() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenThrow(new IllegalArgumentException("2026-12-19 is not a trading day"));
        schedulerAt("2026-12-19T21:00:00Z", service).run();
        verify(EXEC, never()).executeTradeDate(any());
    }

    @Test
    void executionStillRuns_whenSomeSecuritiesWereSkippedForMissingNav() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenReturn(new PhaseResult("NAV", LocalDate.of(2026, 12, 17), PhaseResult.COMPLETED,
                Map.of("generated", 7, "skippedMissingPreviousNav", 1), List.of("7 NAV(s) generated", "Skipped S9")));
        schedulerAt("2026-12-17T21:00:00Z", service).run();
        verify(EXEC).executeTradeDate(LocalDate.of(2026, 12, 17));
    }

    @Test
    void aBlockedOrFailedExecutionIsLoggedNotThrown_andTheNextRunTriesAgain() {
        NavService service = navServiceReturningCompleted();
        when(EXEC.executeTradeDate(any())).thenThrow(new PhaseBlockedException("earlier date unresolved"))
                .thenReturn(new PhaseResult("EXECUTE", LocalDate.of(2026, 12, 17), PhaseResult.PARTIAL, Map.of("failed", 1), List.of("x", "y")));
        NavScheduler scheduler = schedulerAt("2026-12-17T21:00:00Z", service);
        scheduler.run();
        scheduler.run();
        verify(EXEC, times(2)).executeTradeDate(LocalDate.of(2026, 12, 17));
    }

    @Test
    void lateEveningUtcStillMapsToTheSameNewYorkBusinessDate() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-18T01:30:00Z", service).run();          // still 20:30 on 17 Dec in New York
        verify(service).generateNav(LocalDate.of(2026, 12, 17), null, null);
    }

    @Test
    void earlyMorningUtcMapsToThePreviousNewYorkDate() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-17T04:30:00Z", service).run();          // 23:30 on 16 Dec in New York
        verify(service).generateNav(LocalDate.of(2026, 12, 16), null, null);
    }

    @Test
    void timeZoneIsConfigurable() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-17T21:00:00Z", "Asia/Kolkata", service).run();   // 02:30 on 18 Dec in India
        verify(service).generateNav(LocalDate.of(2026, 12, 18), null, null);
    }

    @Test
    void aFailedRunDoesNotKillTheScheduler_andCanBeRerun() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenThrow(new IllegalStateException("db unavailable"))
                .thenReturn(new PhaseResult("NAV", LocalDate.of(2026, 12, 17), PhaseResult.COMPLETED, Map.of("generated", 8), List.of("ok")));
        NavScheduler scheduler = schedulerAt("2026-12-17T21:00:00Z", service);

        scheduler.run();      // fails, swallowed and logged
        scheduler.run();      // rerun succeeds

        verify(service, times(2)).generateNav(LocalDate.of(2026, 12, 17), null, null);
    }

    @Test
    void aNonTradingDayIsLoggedNotThrown() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenThrow(new IllegalArgumentException("2026-12-19 is not a trading day"));
        schedulerAt("2026-12-19T21:00:00Z", service).run();          // Saturday: no exception escapes
        verify(service).generateNav(LocalDate.of(2026, 12, 19), null, null);
    }

    @Test
    void skippedSecuritiesAreReportedButTheRunStillCompletes() {
        NavService service = mock(NavService.class);
        when(service.generateNav(any(), any(), any())).thenReturn(new PhaseResult("NAV", LocalDate.of(2026, 12, 17), PhaseResult.COMPLETED,
                Map.of("generated", 7, "skippedMissingPreviousNav", 1), List.of("7 NAV(s) generated", "Skipped S9: no NAV for previous trading day")));
        schedulerAt("2026-12-17T21:00:00Z", service).run();
    }

    @Test
    void restart_isASecondSchedulerInstanceCallingTheSameIdempotentService() {
        NavService service = navServiceReturningCompleted();
        schedulerAt("2026-12-17T21:00:00Z", service).run();
        schedulerAt("2026-12-17T21:00:05Z", service).run();          // "restarted" scheduler
        verify(service, times(2)).generateNav(LocalDate.of(2026, 12, 17), null, null);
    }

    @Test
    void cronDefaultsToFourPmWeekdaysInNewYork_andIsConfigurable() throws Exception {
        Scheduled scheduled = NavScheduler.class.getMethod("run").getAnnotation(Scheduled.class);
        assertThat(scheduled.cron()).isEqualTo("${fc.scheduler.cron:0 0 16 * * MON-FRI}");
        assertThat(scheduled.zone()).isEqualTo("${fc.scheduler.zone:America/New_York}");
    }

    @Test
    void schedulerBeanExistsOnlyWhenEnabled_disabledByDefault() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(NavScheduler.class, SchedulerConfig.class)
                .withBean(NavService.class, () -> mock(NavService.class))
                .withBean(ExecutionService.class, () -> mock(ExecutionService.class))
                .withBean(Clock.class, Clock::systemUTC);

        runner.run(context -> assertThat(context).doesNotHaveBean(NavScheduler.class));
        runner.withPropertyValues("fc.scheduler.enabled=false").run(context -> assertThat(context).doesNotHaveBean(NavScheduler.class));
        runner.withPropertyValues("fc.scheduler.enabled=true").run(context -> assertThat(context).hasSingleBean(NavScheduler.class));
    }
}
