package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

/** fc_order_status_history_tbl. Insert-only audit trail. */
@Entity
@Table(name = "fc_order_status_history_tbl")
public class OrderStatusHistory {

    @Id
    @Column(name = "history_id", length = 30)
    private String historyId;
    @Column(name = "reference_id", length = 30, nullable = false)
    private String referenceId;
    @Column(name = "status", length = 30, nullable = false)
    private String status;
    @Column(name = "status_at", nullable = false)
    private LocalDateTime statusAt;
    @Column(name = "remarks", length = 500)
    private String remarks;

    protected OrderStatusHistory() {
    }

    public OrderStatusHistory(String historyId, String referenceId, String status, LocalDateTime statusAt,
                              String remarks) {
        this.historyId = historyId;
        this.referenceId = referenceId;
        this.status = status;
        this.statusAt = statusAt;
        this.remarks = remarks;
    }

    public String historyId() { return historyId; }
    public String referenceId() { return referenceId; }
    public String status() { return status; }
    public LocalDateTime statusAt() { return statusAt; }
    public String remarks() { return remarks; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof OrderStatusHistory h && Objects.equals(historyId, h.historyId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(historyId); }
}
