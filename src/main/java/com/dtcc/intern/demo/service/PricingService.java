package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.PricingResult;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure BigDecimal pricing formulas for the five order types. No database access and no
 * rejection decisions: a result that rounds to zero is reported as-is and the Drools rules
 * (FC_PRECISION) decide that it is a business rejection.
 * Scales: NAV 6, units 8, amount 4.
 */
@Service
public class PricingService {

    private static final int UNITS_SCALE = 8;
    private static final int AMOUNT_SCALE = 4;

    /** P01: units = A / N rounded DOWN; amount = A. */
    public PricingResult pricePurchase(BigDecimal amount, BigDecimal nav) {
        return new PricingResult(amount.divide(nav, UNITS_SCALE, RoundingMode.DOWN), amount, nav, null, null, null);
    }

    /** R01: units = A / N rounded HALF_UP; amount = A. */
    public PricingResult priceRedemptionByAmount(BigDecimal amount, BigDecimal nav) {
        return new PricingResult(amount.divide(nav, UNITS_SCALE, RoundingMode.HALF_UP), amount, nav, null, null, null);
    }

    /** R02: units = Q; amount = Q x N rounded HALF_UP. */
    public PricingResult priceRedemptionByShares(BigDecimal shares, BigDecimal nav) {
        return new PricingResult(shares, shares.multiply(nav).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP), nav, null, null, null);
    }

    /** R03: units = H (all eligible holdings); amount = H x N rounded HALF_UP. */
    public PricingResult priceFullLiquidation(BigDecimal holdings, BigDecimal nav) {
        return new PricingResult(holdings, holdings.multiply(nav).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP), nav, null, null, null);
    }

    /** E01: source units = Q; proceeds = Q x N (HALF_UP); destination units = proceeds / D rounded DOWN. */
    public PricingResult priceExchange(BigDecimal shares, BigDecimal sourceNav, BigDecimal destinationNav, String destinationSecurityId) {
        BigDecimal proceeds = shares.multiply(sourceNav).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
        BigDecimal destinationUnits = proceeds.divide(destinationNav, UNITS_SCALE, RoundingMode.DOWN);
        return new PricingResult(shares, proceeds, sourceNav, destinationSecurityId, destinationNav, destinationUnits);
    }
}
