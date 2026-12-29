package com.dtcc.intern.demo.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns Spring scheduling on only when fc.scheduler.enabled=true (off by default for manual testing). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "fc.scheduler.enabled", havingValue = "true")
public class SchedulerConfig {
}
