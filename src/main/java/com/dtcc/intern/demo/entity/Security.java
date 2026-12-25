package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.Objects;

/** fc_security_tbl. Read-only reference data (is_active is SMALLINT 0/1 in the schema). */
@Entity
@Table(name = "fc_security_tbl")
public class Security {

    @Id
    @Column(name = "security_id", length = 20)
    private String securityId;
    @Column(name = "security_description", length = 200, nullable = false)
    private String securityDescription;
    @Column(name = "fund_family_id", length = 20, nullable = false)
    private String fundFamilyId;
    @Column(name = "currency_code", length = 3)
    private String currencyCode;
    @Column(name = "minimum_investment", precision = 20, scale = 4, nullable = false)
    private BigDecimal minimumInvestment;
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected Security() {
    }

    public Security(String securityId, String securityDescription, String fundFamilyId, String currencyCode,
                    BigDecimal minimumInvestment, boolean active) {
        this.securityId = securityId;
        this.securityDescription = securityDescription;
        this.fundFamilyId = fundFamilyId;
        this.currencyCode = currencyCode;
        this.minimumInvestment = minimumInvestment;
        this.active = active;
    }

    public String securityId() { return securityId; }
    public String securityDescription() { return securityDescription; }
    public String fundFamilyId() { return fundFamilyId; }
    public String currencyCode() { return currencyCode; }
    public BigDecimal minimumInvestment() { return minimumInvestment; }
    public boolean active() { return active; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Security s && Objects.equals(securityId, s.securityId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(securityId); }
}
