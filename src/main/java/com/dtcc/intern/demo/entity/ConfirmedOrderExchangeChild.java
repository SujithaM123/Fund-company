package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/** fc_confirmed_orders_exchange_child_tbl. Insert-only. */
@Entity
@Table(name = "fc_confirmed_orders_exchange_child_tbl")
public class ConfirmedOrderExchangeChild {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "destination_nav", precision = 20, scale = 6, nullable = false)
    private BigDecimal destinationNav;
    @Column(name = "destination_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal destinationUnits;

    protected ConfirmedOrderExchangeChild() {
    }

    public ConfirmedOrderExchangeChild(String referenceId, BigDecimal destinationNav, BigDecimal destinationUnits) {
        this.referenceId = referenceId;
        this.destinationNav = destinationNav;
        this.destinationUnits = destinationUnits;
    }

    public String referenceId() { return referenceId; }
    public BigDecimal destinationNav() { return destinationNav; }
    public BigDecimal destinationUnits() { return destinationUnits; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ConfirmedOrderExchangeChild c && Objects.equals(referenceId, c.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
