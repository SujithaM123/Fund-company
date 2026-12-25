package com.dtcc.intern.demo.dto;

import java.time.LocalDate;

public record RejectionPayload(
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
        String stage,
        String errorCode,
        String reason
) {
}
