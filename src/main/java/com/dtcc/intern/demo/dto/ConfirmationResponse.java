package com.dtcc.intern.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Confirmed order with its pricing. nav/units/amount are the source-security pricing; for exchange orders
 * (E01) destinationSecurityId, destinationNav and destinationUnits describe the destination leg, otherwise they are null.
 */
public record ConfirmationResponse(
        String referenceId,
        String orderTypeCode,
        LocalDate tradeDate,
        String distAccId,
        String securityId,
        BigDecimal nav,
        BigDecimal units,
        BigDecimal amount,
        LocalDateTime confirmedAt,
        String destinationSecurityId,
        BigDecimal destinationNav,
        BigDecimal destinationUnits
) {
}
