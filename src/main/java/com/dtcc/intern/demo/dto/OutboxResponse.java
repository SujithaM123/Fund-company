package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.MessageOutbox;

import java.time.LocalDateTime;

/** One outgoing event of GET /api/query/outbox (payload is the stored JSON text). */
public record OutboxResponse(String outboxId, String messageType, String payload, String deliveryStatus, int retryCount,
                             LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static OutboxResponse from(MessageOutbox o) {
        return new OutboxResponse(o.outboxId(), o.messageType(), o.payload(), o.deliveryStatus(), o.retryCount(),
                o.createdAt(), o.updatedAt());
    }
}
