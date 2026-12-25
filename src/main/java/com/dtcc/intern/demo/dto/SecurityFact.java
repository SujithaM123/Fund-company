package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.Security;

import java.math.BigDecimal;

/** Drools fact: security lookup result. {@code role} is SOURCE (order security) or DESTINATION (exchange target). */
public record SecurityFact(
        String role,
        String securityId,
        boolean exists,
        boolean active,
        String fundFamilyId,
        String currencyCode,
        BigDecimal minimumInvestment
) {
    public static final String SOURCE = "SOURCE";
    public static final String DESTINATION = "DESTINATION";

    public static SecurityFact from(String role, String securityId, Security security) {
        if (security == null) {
            return new SecurityFact(role, securityId, false, false, null, null, null);
        }
        return new SecurityFact(role, securityId, true, security.active(), security.fundFamilyId(),
                security.currencyCode(), security.minimumInvestment());
    }
}
