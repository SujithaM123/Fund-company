package com.dtcc.intern.demo.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Application-wide beans: the injectable clock. */
@Configuration
public class AppConfig {

    /** Injectable clock so scheduler behaviour can be tested with a fixed time. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
