package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/** fc_inbound_orders_exchange_child_tbl (E01). Shares its primary key with the order master. */
@Entity
@Table(name = "fc_inbound_orders_exchange_child_tbl")
public class InboundOrderExchangeChild {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "destination_security_id", length = 20, nullable = false)
    private String destinationSecurityId;
    @Column(name = "shares", precision = 20, scale = 8, nullable = false)
    private BigDecimal shares;

    protected InboundOrderExchangeChild() {
    }

    public InboundOrderExchangeChild(String referenceId, String destinationSecurityId, BigDecimal shares) {
        this.referenceId = referenceId;
        this.destinationSecurityId = destinationSecurityId;
        this.shares = shares;
    }

    public String referenceId() { return referenceId; }
    public String destinationSecurityId() { return destinationSecurityId; }
    public BigDecimal shares() { return shares; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof InboundOrderExchangeChild c && Objects.equals(referenceId, c.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
