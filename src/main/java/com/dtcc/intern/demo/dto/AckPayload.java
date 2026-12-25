package com.dtcc.intern.demo.dto;

import java.time.LocalDate;

public record AckPayload(
        String eventId,
        String eventType,
        String referenceId,
        String batchId,
        String messageId,
        String orderTypeCode,
        String distAccId,
        String securityId,
        LocalDate tradeDate,
        String status
) {
}
