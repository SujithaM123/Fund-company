package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.DailyPosition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One security/date row of GET /api/query/positions/daily. */
public record DailyPositionResponse(String securityId, LocalDate businessDate, BigDecimal openingUnits, BigDecimal buyUnits,
                                    BigDecimal sellUnits, BigDecimal closingUnits, LocalDateTime generatedAt) {

    public static DailyPositionResponse from(DailyPosition d) {
        return new DailyPositionResponse(d.securityId(), d.businessDate(), d.openingUnits(), d.buyUnits(), d.sellUnits(),
                d.closingUnits(), d.generatedAt());
    }
}
