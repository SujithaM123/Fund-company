package com.dtcc.intern.demo.dto;

import java.time.LocalDateTime;
import java.util.Map;

/** Inbox message with, for order batches, the count of its inbound orders per order status. */
public record InboxResponse(
        String messageId,
        String messageType,
        LocalDateTime receivedAt,
        String processingStatus,
        Map<String, Integer> orderStatusCounts
) {
}
