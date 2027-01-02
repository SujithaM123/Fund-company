package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;

/** fc_position_daily_position_tbl, primary key (security_id, business_date). */
@Entity
@Table(name = "fc_position_daily_position_tbl")
@IdClass(DailyPosition.Key.class)
public class DailyPosition {

    @Id
    @Column(name = "security_id", length = 20)
    private String securityId;
    @Id
    @Column(name = "business_date")
    private LocalDate businessDate;
    @Column(name = "opening_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal openingUnits;
    @Column(name = "buy_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal buyUnits;
    @Column(name = "sell_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal sellUnits;
    @Column(name = "closing_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal closingUnits;
    @Column(name = "generated_at", nullable = false)
    private LocalDateTime generatedAt;

    protected DailyPosition() {
    }

    public DailyPosition(String securityId, LocalDate businessDate, BigDecimal openingUnits, BigDecimal buyUnits,
                         BigDecimal sellUnits, BigDecimal closingUnits, LocalDateTime generatedAt) {
        this.securityId = securityId;
        this.businessDate = businessDate;
        this.openingUnits = openingUnits;
        this.buyUnits = buyUnits;
        this.sellUnits = sellUnits;
        this.closingUnits = closingUnits;
        this.generatedAt = generatedAt;
    }

    public String securityId() { return securityId; }
    public LocalDate businessDate() { return businessDate; }
    public BigDecimal openingUnits() { return openingUnits; }
    public BigDecimal buyUnits() { return buyUnits; }
    public BigDecimal sellUnits() { return sellUnits; }
    public BigDecimal closingUnits() { return closingUnits; }
    public LocalDateTime generatedAt() { return generatedAt; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof DailyPosition d && Objects.equals(securityId, d.securityId) && Objects.equals(businessDate, d.businessDate));
    }

    @Override
    public int hashCode() { return Objects.hash(securityId, businessDate); }

    /** Composite primary key. */
    public static class Key implements Serializable {
        private String securityId;
        private LocalDate businessDate;

        public Key() {
        }

        public Key(String securityId, LocalDate businessDate) {
            this.securityId = securityId;
            this.businessDate = businessDate;
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof Key k && Objects.equals(securityId, k.securityId) && Objects.equals(businessDate, k.businessDate));
        }

        @Override
        public int hashCode() { return Objects.hash(securityId, businessDate); }
    }
}
