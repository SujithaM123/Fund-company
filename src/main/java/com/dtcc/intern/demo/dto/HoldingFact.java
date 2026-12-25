package com.dtcc.intern.demo.dto;

import java.math.BigDecimal;

/**
 * Drools fact for the FINAL (after-NAV) stage: actual locked holdings plus the values Java
 * priced from the applicable NAV. Rules only compare these numbers; the pricing formulas stay
 * in Java. {@code destinationUnits} is null for everything but E01.
 */
public record HoldingFact(
        BigDecimal holdings,
        BigDecimal sourceNav,
        BigDecimal actualValue,
        BigDecimal pricedUnits,
        BigDecimal pricedAmount,
        BigDecimal destinationUnits
) {
}
