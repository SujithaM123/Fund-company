package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/** fc_confirmed_orders_master_tbl. Insert-only. */
@Entity
@Table(name = "fc_confirmed_orders_master_tbl")
public class ConfirmedOrderMaster {

    @Id
    @Column(name = "reference_id", length = 30)
    private String referenceId;
    @Column(name = "order_type_code", length = 3, nullable = false)
    private String orderTypeCode;
    @Column(name = "nav", precision = 20, scale = 6, nullable = false)
    private BigDecimal nav;
    @Column(name = "units", precision = 20, scale = 8, nullable = false)
    private BigDecimal units;
    @Column(name = "amount", precision = 20, scale = 4, nullable = false)
    private BigDecimal amount;
    @Column(name = "confirmed_at", nullable = false)
    private LocalDateTime confirmedAt;

    protected ConfirmedOrderMaster() {
    }

    public ConfirmedOrderMaster(String referenceId, String orderTypeCode, BigDecimal nav, BigDecimal units,
                                BigDecimal amount, LocalDateTime confirmedAt) {
        this.referenceId = referenceId;
        this.orderTypeCode = orderTypeCode;
        this.nav = nav;
        this.units = units;
        this.amount = amount;
        this.confirmedAt = confirmedAt;
    }

    public String referenceId() { return referenceId; }
    public String orderTypeCode() { return orderTypeCode; }
    public BigDecimal nav() { return nav; }
    public BigDecimal units() { return units; }
    public BigDecimal amount() { return amount; }
    public LocalDateTime confirmedAt() { return confirmedAt; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof ConfirmedOrderMaster c && Objects.equals(referenceId, c.referenceId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(referenceId); }
}
