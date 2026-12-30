package com.dtcc.intern.demo.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/** fc_position_master_tbl. Unique per (dist_acc_id, security_id); units and updated_at change on execution. */
@Entity
@Table(name = "fc_position_master_tbl", uniqueConstraints = @UniqueConstraint(columnNames = {"dist_acc_id", "security_id"}))
public class PositionMaster {

    @Id
    @Column(name = "position_id", length = 30)
    private String positionId;
    @Column(name = "dist_acc_id", length = 30, nullable = false)
    private String distAccId;
    @Column(name = "security_id", length = 20, nullable = false)
    private String securityId;
    @Column(name = "current_units", precision = 20, scale = 8, nullable = false)
    private BigDecimal currentUnits;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected PositionMaster() {
    }

    public PositionMaster(String positionId, String distAccId, String securityId, BigDecimal currentUnits,
                          LocalDateTime updatedAt) {
        this.positionId = positionId;
        this.distAccId = distAccId;
        this.securityId = securityId;
        this.currentUnits = currentUnits;
        this.updatedAt = updatedAt;
    }

    public String positionId() { return positionId; }
    public String distAccId() { return distAccId; }
    public String securityId() { return securityId; }
    public BigDecimal currentUnits() { return currentUnits; }
    public LocalDateTime updatedAt() { return updatedAt; }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof PositionMaster p && Objects.equals(positionId, p.positionId));
    }

    @Override
    public int hashCode() { return Objects.hashCode(positionId); }
}
