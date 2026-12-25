package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/** fc_inbound_orders_master_tbl. Status changes only through InboundOrderRepository.updateStatus. */
@Entity
@Table(name = "fc_inbound_orders_master_tbl")
public class InboundOrderMaster {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "message_id", length = 60, nullable = false)
    private String messageId;
    @Column(name = "batch_id", length = 30, nullable = false)
    private String batchId;
    @Column(name = "order_type_code", length = 3, nullable = false)
    private String orderTypeCode;
    @Column(name = "dist_acc_id", length = 30, nullable = false)
    private String distAccId;
    @Column(name = "security_id", length = 20, nullable = false)
    private String securityId;
    @Column(name = "trade_date", nullable = false)
    private LocalDate tradeDate;
    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;
    @Column(name = "status", length = 30, nullable = false)
    private String status;

    protected InboundOrderMaster() {
    }

    public InboundOrderMaster(String referenceId, String messageId, String batchId, String orderTypeCode,
                              String distAccId, String securityId, LocalDate tradeDate, LocalDateTime receivedAt,
                              String status) {
        this.referenceId = referenceId;
        this.messageId = messageId;
        this.batchId = batchId;
        this.orderTypeCode = orderTypeCode;
        this.distAccId = distAccId;
        this.securityId = securityId;
        this.tradeDate = tradeDate;
        this.receivedAt = receivedAt;
        this.status = status;
    }

    public String referenceId() { return referenceId; }
    public String messageId() { return messageId; }
    public String batchId() { return batchId; }
    public String orderTypeCode() { return orderTypeCode; }
    public String distAccId() { return distAccId; }
    public String securityId() { return securityId; }
    public LocalDate tradeDate() { return tradeDate; }
    public LocalDateTime receivedAt() { return receivedAt; }
    public String status() { return status; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof InboundOrderMaster m && Objects.equals(referenceId, m.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
