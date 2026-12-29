package com.dtcc.intern.demo.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Registers the typed configuration properties (NAV bootstrap prices) and the injectable clock. */
@Configuration
@EnableConfigurationProperties(NavBootstrapProperties.class)
public class AppConfig {

    /** Injectable clock so scheduler behaviour can be tested with a fixed time. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
