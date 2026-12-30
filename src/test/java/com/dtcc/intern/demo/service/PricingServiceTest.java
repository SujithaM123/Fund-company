package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.PricingResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure formula tests (section 5.2) - no Spring context, no database. */
class PricingServiceTest {

    private final PricingService pricing = new PricingService();

    @Test
    void purchase_unitsRoundDown() {
        // 10000 / 3 = 3333.333333333... -> DOWN to 8dp
        PricingResult result = pricing.pricePurchase(new BigDecimal("10000"), new BigDecimal("3"));
        assertThat(result.units()).isEqualByComparingTo("3333.33333333");
        assertThat(result.amount()).isEqualByComparingTo("10000");
    }

    @Test
    void purchase_seedScenario_ord001() {
        PricingResult result = pricing.pricePurchase(new BigDecimal("10000"), new BigDecimal("10"));
        assertThat(result.units()).isEqualByComparingTo("1000");
    }

    @Test
    void redemptionByAmount_unitsRoundHalfUp() {
        // 1200 / 10 = 120 exactly for the seed scenario (ORD003)
        PricingResult result = pricing.priceRedemptionByAmount(new BigDecimal("1200"), new BigDecimal("10"));
        assertThat(result.units()).isEqualByComparingTo("120");
        assertThat(result.amount()).isEqualByComparingTo("1200");
    }

    @Test
    void redemptionByShares_seedScenario_ord004() {
        PricingResult result = pricing.priceRedemptionByShares(new BigDecimal("75.5"), new BigDecimal("20"));
        assertThat(result.units()).isEqualByComparingTo("75.5");
        assertThat(result.amount()).isEqualByComparingTo("1510.0000");
    }

    @Test
    void fullLiquidation_seedScenario_ord005() {
        PricingResult result = pricing.priceFullLiquidation(new BigDecimal("30"), new BigDecimal("10"));
        assertThat(result.units()).isEqualByComparingTo("30");
        assertThat(result.amount()).isEqualByComparingTo("300.0000");
    }

    @Test
    void exchange_successfulScenario() {
        // 60 source units, NAV 10, destination NAV 20 -> proceeds 600, 30 destination units
        PricingResult result = pricing.priceExchange(new BigDecimal("60"), new BigDecimal("10"),
                new BigDecimal("20"), "DEST01");
        assertThat(result.units()).isEqualByComparingTo("60");
        assertThat(result.amount()).isEqualByComparingTo("600.0000");
        assertThat(result.destinationUnits()).isEqualByComparingTo("30");
        assertThat(result.destinationSecurityId()).isEqualTo("DEST01");
    }

    @Test
    void exchange_destinationUnitsRoundDown() {
        // proceeds 100, destination NAV 3 -> 33.33333333 rounded DOWN, never up into extra units
        PricingResult result = pricing.priceExchange(new BigDecimal("10"), new BigDecimal("10"),
                new BigDecimal("3"), "DEST01");
        assertThat(result.destinationUnits()).isEqualByComparingTo("33.33333333");
    }

    @Test
    void purchase_unitsRoundedToZeroAreReportedNotRejected() {
        // the pricing formula is pure; the Drools FC_PRECISION rule rejects a zero result
        PricingResult result = pricing.pricePurchase(new BigDecimal("0.000000001"), new BigDecimal("1000000"));
        assertThat(result.units()).isEqualByComparingTo("0");
    }

    @Test
    void redemptionByAmount_roundsHalfUpAtEighthDecimal() {
        // 1 / 3 = 0.333333333.. -> 0.33333333 ; 2 / 3 = 0.666666666.. -> 0.66666667 (half-up)
        assertThat(pricing.priceRedemptionByAmount(new BigDecimal("1"), new BigDecimal("3")).units()).isEqualByComparingTo("0.33333333");
        assertThat(pricing.priceRedemptionByAmount(new BigDecimal("2"), new BigDecimal("3")).units()).isEqualByComparingTo("0.66666667");
    }

    @Test
    void purchase_roundsDownWhereRedemptionRoundsUp() {
        BigDecimal two = new BigDecimal("2");
        BigDecimal three = new BigDecimal("3");
        assertThat(pricing.pricePurchase(two, three).units()).isEqualByComparingTo("0.66666666");
        assertThat(pricing.priceRedemptionByAmount(two, three).units()).isEqualByComparingTo("0.66666667");
    }

    @Test
    void amounts_useFourDecimalsHalfUp() {
        // 0.12345 shares x NAV 0.5 = 0.061725 -> 0.0617 (4dp, half-up)
        assertThat(pricing.priceRedemptionByShares(new BigDecimal("0.12345"), new BigDecimal("0.5")).amount()).isEqualByComparingTo("0.0617");
        // 0.0000502 x 1 = 0.0000502 -> 0.0001 (half-up)
        assertThat(pricing.priceFullLiquidation(new BigDecimal("0.00005"), new BigDecimal("1.0")).amount()).isEqualByComparingTo("0.0001");
    }

    @Test
    void exchange_proceedsRoundHalfUpThenDestinationUnitsRoundDown() {
        // 1 x 0.33335 = 0.33335 -> 0.3334 (half-up); 0.3334 / 0.3 = 1.11133333.. -> 1.11133333 (down)
        PricingResult result = pricing.priceExchange(new BigDecimal("1"), new BigDecimal("0.33335"), new BigDecimal("0.3"), "D");
        assertThat(result.amount()).isEqualByComparingTo("0.3334");
        assertThat(result.destinationUnits()).isEqualByComparingTo("1.11133333");
    }
}
