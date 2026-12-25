package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

/** fc_message_outbox_tbl (payload is TEXT). This phase only inserts PENDING rows. */
@Entity
@Table(name = "fc_message_outbox_tbl")
public class MessageOutbox {

    @Id
    @Column(name = "outbox_id", length = 30)
    private String outboxId;
    @Column(name = "message_type", length = 30, nullable = false)
    private String messageType;
    @Column(name = "payload", nullable = false)
    private String payload;
    @Column(name = "delivery_status", length = 20, nullable = false)
    private String deliveryStatus;
    @Column(name = "retry_count", nullable = false)
    private int retryCount;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected MessageOutbox() {
    }

    public MessageOutbox(String outboxId, String messageType, String payload, String deliveryStatus, int retryCount,
                         LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.outboxId = outboxId;
        this.messageType = messageType;
        this.payload = payload;
        this.deliveryStatus = deliveryStatus;
        this.retryCount = retryCount;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String outboxId() { return outboxId; }
    public String messageType() { return messageType; }
    public String payload() { return payload; }
    public String deliveryStatus() { return deliveryStatus; }
    public int retryCount() { return retryCount; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof MessageOutbox m && Objects.equals(outboxId, m.outboxId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(outboxId); }
}
