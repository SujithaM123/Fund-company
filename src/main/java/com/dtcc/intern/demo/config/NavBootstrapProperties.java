package com.dtcc.intern.demo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Initial (previous-trading-day) NAV used only by the explicit NAV bootstrap operation, mapped by security id so it
 * does not depend on row order. Securities without an entry get {@code defaultPrice}. These are demo assumptions, not
 * real prices; list both the original and the migrated identifier of a security if both may occur.
 */
@ConfigurationProperties(prefix = "fc.nav.bootstrap")
public record NavBootstrapProperties(@DefaultValue("10") BigDecimal defaultPrice, @DefaultValue Map<String, BigDecimal> prices) {

    public BigDecimal priceFor(String securityId) {
        BigDecimal configured = prices.get(securityId);
        return configured != null ? configured : defaultPrice;
    }
}
