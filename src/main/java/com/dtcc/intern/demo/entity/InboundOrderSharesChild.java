package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/** fc_inbound_orders_shares_child_tbl (R02). Shares its primary key with the order master. */
@Entity
@Table(name = "fc_inbound_orders_shares_child_tbl")
public class InboundOrderSharesChild {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "shares", precision = 20, scale = 8, nullable = false)
    private BigDecimal shares;

    protected InboundOrderSharesChild() {
    }

    public InboundOrderSharesChild(String referenceId, BigDecimal shares) {
        this.referenceId = referenceId;
        this.shares = shares;
    }

    public String referenceId() { return referenceId; }
    public BigDecimal shares() { return shares; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof InboundOrderSharesChild c && Objects.equals(referenceId, c.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
