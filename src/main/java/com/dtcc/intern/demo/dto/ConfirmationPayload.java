package com.dtcc.intern.demo.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ConfirmationPayload(
        String eventId,
        String eventType,
        String referenceId,
        String batchId,
        String messageId,
        String orderTypeCode,
        String distAccId,
        String securityId,
        LocalDate tradeDate,
        String status,
        BigDecimal nav,
        BigDecimal units,
        BigDecimal amount,
        String destinationSecurityId,
        BigDecimal destinationNav,
        BigDecimal destinationUnits
) {
}
