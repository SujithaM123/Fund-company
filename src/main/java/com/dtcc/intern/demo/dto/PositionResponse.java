package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.PositionMaster;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One current holding of GET /api/query/positions. */
public record PositionResponse(String positionId, String distAccId, String securityId, BigDecimal currentUnits,
                               LocalDateTime updatedAt) {

    public static PositionResponse from(PositionMaster p) {
        return new PositionResponse(p.positionId(), p.distAccId(), p.securityId(), p.currentUnits(), p.updatedAt());
    }
}
