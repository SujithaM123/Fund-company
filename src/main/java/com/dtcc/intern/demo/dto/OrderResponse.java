package com.dtcc.intern.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Inbound order with its single typed child flattened (amount / shares / exchange destination). */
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
        BigDecimal amount,
        String currencyCode,
        BigDecimal shares,
        String destinationSecurityId
) {
}
