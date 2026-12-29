package com.dtcc.intern.demo.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers the typed configuration properties (NAV bootstrap prices). */
@Configuration
@EnableConfigurationProperties(NavBootstrapProperties.class)
public class AppConfig {
}
