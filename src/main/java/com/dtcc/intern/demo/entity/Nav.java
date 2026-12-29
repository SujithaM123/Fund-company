package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/** fc_nav_tbl, primary key (security_id, nav_date). One NAV per security per date; never overwritten. */
@Entity
@Table(name = "fc_nav_tbl")
@IdClass(Nav.Key.class)
public class Nav {

    @Id
    @Column(name = "security_id", length = 20)
    private String securityId;
    @Id
    @Column(name = "nav_date")
    private LocalDate navDate;
    @Column(name = "nav_value", precision = 20, scale = 6, nullable = false)
    private BigDecimal navValue;

    protected Nav() {
    }

    public Nav(String securityId, LocalDate navDate, BigDecimal navValue) {
        this.securityId = securityId;
        this.navDate = navDate;
        this.navValue = navValue;
    }

    public String securityId() { return securityId; }
    public LocalDate navDate() { return navDate; }
    public BigDecimal navValue() { return navValue; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Nav n && Objects.equals(securityId, n.securityId) && Objects.equals(navDate, n.navDate));
    }

    @Override
    public int hashCode() { return Objects.hash(securityId, navDate); }

    /** Composite primary key. */
    public static class Key implements Serializable {
        private String securityId;
        private LocalDate navDate;

        public Key() {
        }

        public Key(String securityId, LocalDate navDate) {
            this.securityId = securityId;
            this.navDate = navDate;
        }

        @Override
        public boolean equals(Object o) {
            return this == o || (o instanceof Key k && Objects.equals(securityId, k.securityId) && Objects.equals(navDate, k.navDate));
        }

        @Override
        public int hashCode() { return Objects.hash(securityId, navDate); }
    }
}
