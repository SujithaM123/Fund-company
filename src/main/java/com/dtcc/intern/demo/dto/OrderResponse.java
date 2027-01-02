package com.dtcc.intern.demo.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Inbound order with its single typed child flattened. Only the fields that apply to the order type are serialized:
 * P01/R01 amount + currencyCode, R02 shares, E01 shares + destinationSecurityId, R03 none of them.
 */
public record OrderResponse(
        String referenceId,
        String messageId,
        String batchId,
        String orderTypeCode,
        String distAccId,
        String securityId,
        LocalDate tradeDate,
        LocalDateTime receivedAt,
        String status,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal amount,
        @JsonInclude(JsonInclude.Include.NON_NULL) String currencyCode,
        @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal shares,
        @JsonInclude(JsonInclude.Include.NON_NULL) String destinationSecurityId
) {
}
