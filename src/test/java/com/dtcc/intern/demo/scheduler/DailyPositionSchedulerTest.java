package com.dtcc.intern.demo.scheduler;

import com.dtcc.intern.demo.config.SchedulerConfig;
import com.dtcc.intern.demo.service.DailyPositionAutomationService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.Scheduled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DailyPositionSchedulerTest {

    @Test
    void aFailedPollIsSwallowed_andTheNextPollRetries() {
        DailyPositionAutomationService automation = mock(DailyPositionAutomationService.class);
        when(automation.generateDue()).thenThrow(new IllegalStateException("db down")).thenReturn(java.util.List.of());
        DailyPositionScheduler scheduler = new DailyPositionScheduler(automation);

        assertThatCode(scheduler::poll).doesNotThrowAnyException();
        assertThatCode(scheduler::poll).doesNotThrowAnyException();
        verify(automation, times(2)).generateDue();
    }

    @Test
    void pollsEveryFiveMinutesInTheCalendarZone_andRecoversShortlyAfterStartup() throws Exception {
        Scheduled poll = DailyPositionScheduler.class.getMethod("poll").getAnnotation(Scheduled.class);
        assertThat(poll.cron()).isEqualTo("${fc.daily.poll-cron:0 */5 * * * *}");
        assertThat(poll.zone()).isEqualTo("${fc.calendar.zone:Asia/Kolkata}");
        assertThat(DailyPositionScheduler.class.getMethod("recoverOnStartup").getAnnotation(Scheduled.class).initialDelayString())
                .isEqualTo("${fc.daily.startup-delay-ms:30000}");
    }

    @Test
    void existsOnlyWhenTheSchedulerIsEnabled_likeTheNavScheduler() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(DailyPositionScheduler.class, SchedulerConfig.class)
                .withBean(DailyPositionAutomationService.class, () -> mock(DailyPositionAutomationService.class));
        runner.run(context -> assertThat(context).doesNotHaveBean(DailyPositionScheduler.class));
        runner.withPropertyValues("fc.scheduler.enabled=true", "fc.daily.startup-delay-ms=3600000")
                .run(context -> assertThat(context).hasSingleBean(DailyPositionScheduler.class));
    }
}
