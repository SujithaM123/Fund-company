package com.dtcc.intern.demo.dto;

import java.math.BigDecimal;

/** Pure calculation output of one of the five order-type pricing formulas (section 5.2). */
public record PricingResult(
        BigDecimal units,
        BigDecimal amount,
        BigDecimal nav,
        String destinationSecurityId,
        BigDecimal destinationNav,
        BigDecimal destinationUnits
) {
}
