package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.Nav;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One NAV row of GET /api/query/nav. */
public record NavResponse(String securityId, LocalDate navDate, BigDecimal navValue) {

    public static NavResponse from(Nav n) {
        return new NavResponse(n.securityId(), n.navDate(), n.navValue());
    }
}
