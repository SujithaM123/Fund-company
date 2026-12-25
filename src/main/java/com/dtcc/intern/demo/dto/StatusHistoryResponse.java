package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.OrderStatusHistory;

import java.time.LocalDateTime;

/** One lifecycle step of GET /api/query/orders/{ref}/history. */
public record StatusHistoryResponse(String historyId, String referenceId, String status, LocalDateTime statusAt, String remarks) {

    public static StatusHistoryResponse from(OrderStatusHistory h) {
        return new StatusHistoryResponse(h.historyId(), h.referenceId(), h.status(), h.statusAt(), h.remarks());
    }
}
