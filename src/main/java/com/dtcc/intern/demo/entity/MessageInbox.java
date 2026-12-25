package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

/** fc_message_inbox_tbl. Only processing_status changes after insert. */
@Entity
@Table(name = "fc_message_inbox_tbl")
public class MessageInbox {

    @Id
    @Column(name = "message_id", length = 60)
    private String messageId;
    @Column(name = "message_type", length = 30, nullable = false)
    private String messageType;
    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;
    @Column(name = "processing_status", length = 20, nullable = false)
    private String processingStatus;

    protected MessageInbox() {
    }

    public MessageInbox(String messageId, String messageType, LocalDateTime receivedAt, String processingStatus) {
        this.messageId = messageId;
        this.messageType = messageType;
        this.receivedAt = receivedAt;
        this.processingStatus = processingStatus;
    }

    public String messageId() { return messageId; }
    public String messageType() { return messageType; }
    public LocalDateTime receivedAt() { return receivedAt; }
    public String processingStatus() { return processingStatus; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof MessageInbox m && Objects.equals(messageId, m.messageId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(messageId); }
}
