package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Objects;

/** fc_distributor_account_tbl. Read-only reference data. */
@Entity
@Table(name = "fc_distributor_account_tbl")
public class DistributorAccount {

    @Id
    @Column(name = "dist_acc_id", length = 30)
    private String distAccId;
    @Column(name = "dist_acc_name", length = 100, nullable = false)
    private String distAccName;
    @Column(name = "dist_acc_no", length = 30, nullable = false, unique = true)
    private String distAccNo;
    @Column(name = "ocode", length = 30)
    private String ocode;
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected DistributorAccount() {
    }

    public DistributorAccount(String distAccId, String distAccName, String distAccNo, String ocode, boolean active) {
        this.distAccId = distAccId;
        this.distAccName = distAccName;
        this.distAccNo = distAccNo;
        this.ocode = ocode;
        this.active = active;
    }

    public String distAccId() { return distAccId; }
    public String distAccName() { return distAccName; }
    public String distAccNo() { return distAccNo; }
    public String ocode() { return ocode; }
    public boolean active() { return active; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof DistributorAccount a && Objects.equals(distAccId, a.distAccId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(distAccId); }
}
