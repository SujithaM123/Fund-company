package com.dtcc.intern.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Confirmed order; the destination fields are only populated for exchange orders. */
public record ConfirmationResponse(
        String referenceId,
        String orderTypeCode,
        BigDecimal nav,
        BigDecimal units,
        BigDecimal amount,
        LocalDateTime confirmedAt,
        String destinationSecurityId,
        BigDecimal destinationNav,
        BigDecimal destinationUnits
) {
}
