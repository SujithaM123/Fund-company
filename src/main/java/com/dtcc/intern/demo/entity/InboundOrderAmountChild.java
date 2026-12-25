package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/** fc_inbound_orders_amount_child_tbl (P01, R01). Shares its primary key with the order master. */
@Entity
@Table(name = "fc_inbound_orders_amount_child_tbl")
public class InboundOrderAmountChild {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "amount", precision = 20, scale = 4, nullable = false)
    private BigDecimal amount;
    @Column(name = "currency_code", length = 3, nullable = false)
    private String currencyCode;

    protected InboundOrderAmountChild() {
    }

    public InboundOrderAmountChild(String referenceId, BigDecimal amount, String currencyCode) {
        this.referenceId = referenceId;
        this.amount = amount;
        this.currencyCode = currencyCode;
    }

    public String referenceId() { return referenceId; }
    public BigDecimal amount() { return amount; }
    public String currencyCode() { return currencyCode; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof InboundOrderAmountChild c && Objects.equals(referenceId, c.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
