package com.dtcc.intern.demo.service;

import com.dtcc.intern.demo.dto.AccountFact;
import com.dtcc.intern.demo.dto.HoldingFact;
import com.dtcc.intern.demo.dto.OrderFact;
import com.dtcc.intern.demo.dto.SecurityFact;
import com.dtcc.intern.demo.dto.ValidationResult;
import com.dtcc.intern.demo.exception.RuleCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure Drools rule tests: no database, facts are built by hand. */
class RuleEngineServiceTest {

    private static RuleEngineService engine;

    private static final AccountFact ACTIVE_ACCOUNT = new AccountFact("ACC1", true, true);
    private static final SecurityFact SOURCE = security(SecurityFact.SOURCE, "SEC1", true, "FF1", "USD", "1000");
    private static final SecurityFact DESTINATION = security(SecurityFact.DESTINATION, "SEC2", true, "FF1", "USD", "500");

    @BeforeAll
    static void startEngine() {
        engine = new RuleEngineService();
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static SecurityFact security(String role, String id, boolean active, String family, String currency, String min) {
        return new SecurityFact(role, id, true, active, family, currency, d(min));
    }

    private static OrderFact order(String stage, String type, boolean amountChild, boolean sharesChild, boolean exchangeChild,
                                   String amount, String shares) {
        return new OrderFact(stage, type, true, false, amountChild, sharesChild, exchangeChild,
                amount == null ? null : d(amount), amountChild ? "USD" : null, shares == null ? null : d(shares),
                "SEC1", exchangeChild ? "SEC2" : null);
    }

    private static OrderFact purchase(String amount) {
        return order(OrderFact.RECEIPT, "P01", true, false, false, amount, null);
    }

    private static OrderFact exchange(String stage, String shares) {
        return order(stage, "E01", false, false, true, null, shares);
    }

    private ValidationResult receipt(OrderFact order, AccountFact account, SecurityFact source, SecurityFact destination) {
        return engine.validateReceipt(order, account, source, destination);
    }

    private static HoldingFact holding(String holdings, String nav, String units, String amount, String destUnits) {
        BigDecimal h = d(holdings);
        return new HoldingFact(h, d(nav), h.multiply(d(nav)), d(units), d(amount), destUnits == null ? null : d(destUnits));
    }

    private void assertRejected(ValidationResult result, RuleCode code) {
        assertThat(result.valid()).isFalse();
        assertThat(result.ruleCode()).isEqualTo(code);
        assertThat(result.reason()).isNotBlank();
    }

    // ---------------------------------------------------------------- receipt stage

    @Test
    void receipt_purchase_valid() {
        assertThat(receipt(purchase("10000"), ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
    }

    @Test
    void receipt_purchase_atExactMinimumIsValid() {
        assertThat(receipt(purchase("1000"), ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
    }

    @Test
    void receipt_purchase_belowMinimum() {
        assertRejected(receipt(purchase("999.9999"), ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_MIN_INV);
    }

    @Test
    void receipt_purchase_currencyMismatch() {
        SecurityFact eur = security(SecurityFact.SOURCE, "SEC1", true, "FF1", "EUR", "1000");
        assertRejected(receipt(purchase("5000"), ACTIVE_ACCOUNT, eur, null), RuleCode.FC_CCY_MATCH);
    }

    @Test
    void receipt_securityWithoutCurrency_failsCurrencyMatch() {
        SecurityFact none = new SecurityFact(SecurityFact.SOURCE, "SEC1", true, true, "FF1", null, d("1000"));
        assertRejected(receipt(purchase("5000"), ACTIVE_ACCOUNT, none, null), RuleCode.FC_CCY_MATCH);
    }

    @Test
    void receipt_inactiveAccount() {
        assertRejected(receipt(purchase("5000"), new AccountFact("ACC1", true, false), SOURCE, null), RuleCode.FC_ACC_ACTIVE);
    }

    @Test
    void receipt_missingAccount() {
        assertRejected(receipt(purchase("5000"), new AccountFact("ACC9", false, false), SOURCE, null), RuleCode.FC_ACC_ACTIVE);
    }

    @Test
    void receipt_inactiveSecurity() {
        SecurityFact inactive = security(SecurityFact.SOURCE, "SEC1", false, "FF1", "USD", "1000");
        assertRejected(receipt(purchase("5000"), ACTIVE_ACCOUNT, inactive, null), RuleCode.FC_SEC_ACTIVE);
    }

    @Test
    void receipt_nonPositiveAmount() {
        assertRejected(receipt(purchase("0"), ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_SHARES_POSITIVE);
    }

    @Test
    void receipt_wrongChildShape_purchaseWithSharesChild() {
        OrderFact bad = order(OrderFact.RECEIPT, "P01", true, true, false, "5000", "1");
        assertRejected(receipt(bad, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
    }

    @Test
    void receipt_wrongChildShape_purchaseWithoutChild() {
        OrderFact bad = order(OrderFact.RECEIPT, "P01", false, false, false, null, null);
        assertRejected(receipt(bad, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
    }

    @Test
    void receipt_unknownOrderType() {
        OrderFact bad = new OrderFact(OrderFact.RECEIPT, "XYZ", false, false, false, false, false, null, null, null, "SEC1", null);
        assertRejected(receipt(bad, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
    }

    @Test
    void receipt_duplicateOrder() {
        OrderFact dup = new OrderFact(OrderFact.RECEIPT, "P01", true, true, true, false, false, d("5000"), "USD", null, "SEC1", null);
        assertRejected(receipt(dup, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_DUPLICATE);
    }

    @Test
    void receipt_redemptionByAmount_validAndInvalid() {
        OrderFact ok = order(OrderFact.RECEIPT, "R01", true, false, false, "1200", null);
        assertThat(receipt(ok, ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
        // R01 is not subject to the purchase minimum
        OrderFact small = order(OrderFact.RECEIPT, "R01", true, false, false, "10", null);
        assertThat(receipt(small, ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
        OrderFact noChild = order(OrderFact.RECEIPT, "R01", false, false, false, null, null);
        assertRejected(receipt(noChild, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
        OrderFact negative = order(OrderFact.RECEIPT, "R01", true, false, false, "-5", null);
        assertRejected(receipt(negative, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_SHARES_POSITIVE);
    }

    @Test
    void receipt_redemptionByShares_validAndInvalid() {
        OrderFact ok = order(OrderFact.RECEIPT, "R02", false, true, false, null, "75.5");
        assertThat(receipt(ok, ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
        OrderFact zero = order(OrderFact.RECEIPT, "R02", false, true, false, null, "0");
        assertRejected(receipt(zero, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_SHARES_POSITIVE);
        OrderFact wrong = order(OrderFact.RECEIPT, "R02", true, false, false, "5", null);
        assertRejected(receipt(wrong, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
    }

    @Test
    void receipt_fullLiquidation_validAndInvalid() {
        OrderFact ok = order(OrderFact.RECEIPT, "R03", false, false, false, null, null);
        assertThat(receipt(ok, ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
        OrderFact extra = order(OrderFact.RECEIPT, "R03", false, true, false, null, "5");
        assertRejected(receipt(extra, ACTIVE_ACCOUNT, SOURCE, null), RuleCode.FC_CONTRACT);
    }

    @Test
    void receipt_exchange_valid() {
        assertThat(receipt(exchange(OrderFact.RECEIPT, "30"), ACTIVE_ACCOUNT, SOURCE, DESTINATION).valid()).isTrue();
    }

    @Test
    void receipt_exchange_sameSourceAndDestination() {
        OrderFact same = new OrderFact(OrderFact.RECEIPT, "E01", true, false, false, false, true, null, null, d("30"), "SEC1", "SEC1");
        SecurityFact sameDest = security(SecurityFact.DESTINATION, "SEC1", true, "FF1", "USD", "500");
        assertRejected(receipt(same, ACTIVE_ACCOUNT, SOURCE, sameDest), RuleCode.FC_EX_DIFF_SEC);
    }

    @Test
    void receipt_exchange_differentFamily() {
        SecurityFact other = security(SecurityFact.DESTINATION, "SEC2", true, "FF2", "USD", "500");
        assertRejected(receipt(exchange(OrderFact.RECEIPT, "30"), ACTIVE_ACCOUNT, SOURCE, other), RuleCode.FC_EX_SAME_FAMILY);
    }

    @Test
    void receipt_exchange_currencyMismatch() {
        SecurityFact eur = security(SecurityFact.DESTINATION, "SEC2", true, "FF1", "EUR", "500");
        assertRejected(receipt(exchange(OrderFact.RECEIPT, "30"), ACTIVE_ACCOUNT, SOURCE, eur), RuleCode.FC_CCY_MATCH);
    }

    @Test
    void receipt_exchange_destinationInactiveOrMissing() {
        SecurityFact inactive = security(SecurityFact.DESTINATION, "SEC2", false, "FF1", "USD", "500");
        assertRejected(receipt(exchange(OrderFact.RECEIPT, "30"), ACTIVE_ACCOUNT, SOURCE, inactive), RuleCode.FC_SEC_ACTIVE);
        SecurityFact missing = SecurityFact.from(SecurityFact.DESTINATION, "SEC2", null);
        assertRejected(receipt(exchange(OrderFact.RECEIPT, "30"), ACTIVE_ACCOUNT, SOURCE, missing), RuleCode.FC_SEC_ACTIVE);
    }

    @Test
    void receipt_exchange_nonPositiveShares() {
        assertRejected(receipt(exchange(OrderFact.RECEIPT, "0"), ACTIVE_ACCOUNT, SOURCE, DESTINATION), RuleCode.FC_SHARES_POSITIVE);
    }

    @Test
    void receipt_stage_doesNotApplyHoldingsRules() {
        // no HoldingFact at receipt: a redemption larger than any holding still passes receipt
        OrderFact big = order(OrderFact.RECEIPT, "R02", false, true, false, null, "999999");
        assertThat(receipt(big, ACTIVE_ACCOUNT, SOURCE, null).valid()).isTrue();
    }

    // ---------------------------------------------------------------- final stage

    private ValidationResult fin(OrderFact order, SecurityFact destination, HoldingFact holding) {
        return engine.validateFinal(order, ACTIVE_ACCOUNT, SOURCE, destination, holding);
    }

    private static OrderFact finalOrder(String type, String amount, String shares) {
        return switch (type) {
            case "P01", "R01" -> order(OrderFact.FINAL, type, true, false, false, amount, null);
            case "R02" -> order(OrderFact.FINAL, type, false, true, false, null, shares);
            case "R03" -> order(OrderFact.FINAL, type, false, false, false, null, null);
            default -> exchange(OrderFact.FINAL, shares);
        };
    }

    @Test
    void final_purchase_validAndRoundedToZero() {
        assertThat(fin(finalOrder("P01", "10000", null), null, holding("500", "10", "1000", "10000", null)).valid()).isTrue();
        assertRejected(fin(finalOrder("P01", "10000", null), null, holding("500", "10", "0", "10000", null)), RuleCode.FC_PRECISION);
    }

    @Test
    void final_redemptionByAmount_sufficientAndInsufficient() {
        // 150 units * NAV 10 = 1500 value; 1200 requested -> ok
        assertThat(fin(finalOrder("R01", "1200", null), null, holding("150", "10", "120", "1200", null)).valid()).isTrue();
        // NAV fell to 5: value 750 < 1200
        assertRejected(fin(finalOrder("R01", "1200", null), null, holding("150", "5", "240", "1200", null)), RuleCode.FC_VALUE_ACTUAL);
    }

    @Test
    void final_redemptionByAmount_exactlyEqualsValue() {
        assertThat(fin(finalOrder("R01", "1500", null), null, holding("150", "10", "150", "1500", null)).valid()).isTrue();
    }

    @Test
    void final_redemptionByAmount_roundedUnitsExceedHoldings() {
        // value covers the amount but the rounded unit figure is still above holdings
        assertRejected(fin(finalOrder("R01", "1200", null), null, holding("150", "10", "150.00000001", "1200", null)),
                RuleCode.FC_VALUE_ACTUAL);
    }

    @Test
    void final_redemptionByShares_sufficientAndInsufficient() {
        assertThat(fin(finalOrder("R02", null, "75.5"), null, holding("200", "20", "75.5", "1510", null)).valid()).isTrue();
        assertRejected(fin(finalOrder("R02", null, "250"), null, holding("200", "20", "250", "5000", null)), RuleCode.FC_SHARES_ACTUAL);
    }

    @Test
    void final_fullLiquidation_nonZeroAndZero() {
        assertThat(fin(finalOrder("R03", null, null), null, holding("30", "10", "30", "300", null)).valid()).isTrue();
        assertRejected(fin(finalOrder("R03", null, null), null, holding("0", "10", "0", "0", null)), RuleCode.FC_SHARES_ACTUAL);
    }

    @Test
    void final_fullLiquidation_roundedZeroAmount() {
        assertRejected(fin(finalOrder("R03", null, null), null, holding("0.00000001", "0.000001", "0.00000001", "0", null)),
                RuleCode.FC_PRECISION);
    }

    @Test
    void final_exchange_success() {
        // 60 source units @10 = 600 proceeds >= 500 minimum; destination NAV 20 -> 30 units
        assertThat(fin(finalOrder("E01", null, "60"), DESTINATION, holding("100", "10", "60", "600", "30")).valid()).isTrue();
    }

    @Test
    void final_exchange_insufficientSourceShares_takesPriorityOverMinimum() {
        // acceptance scenario ORD006: holdings 0, 30 shares @10 = 300 (< 500 minimum too)
        ValidationResult result = fin(finalOrder("E01", null, "30"), DESTINATION, holding("0", "10", "30", "300", "15"));
        assertRejected(result, RuleCode.FC_SHARES_ACTUAL);
        assertThat(result.violations()).extracting(ValidationResult.Violation::code)
                .contains(RuleCode.FC_SHARES_ACTUAL, RuleCode.FC_EX_MIN_ACTUAL);
    }

    @Test
    void final_exchange_belowDestinationMinimum() {
        assertRejected(fin(finalOrder("E01", null, "30"), DESTINATION, holding("100", "10", "30", "300", "15")), RuleCode.FC_EX_MIN_ACTUAL);
    }

    @Test
    void final_exchange_destinationUnitsRoundedToZero() {
        assertRejected(fin(finalOrder("E01", null, "60"), DESTINATION, holding("100", "10", "60", "600", "0")), RuleCode.FC_PRECISION);
    }

    @Test
    void final_recheck_accountDeactivatedAfterReceipt() {
        ValidationResult result = engine.validateFinal(finalOrder("P01", "10000", null), new AccountFact("ACC1", true, false), SOURCE,
                null, holding("500", "10", "1000", "10000", null));
        assertRejected(result, RuleCode.FC_ACC_ACTIVE);
    }

    @Test
    void final_recheck_exchangeFamilyChangedAfterReceipt() {
        SecurityFact moved = security(SecurityFact.DESTINATION, "SEC2", true, "FF9", "USD", "500");
        assertRejected(fin(finalOrder("E01", null, "60"), moved, holding("100", "10", "60", "600", "30")), RuleCode.FC_EX_SAME_FAMILY);
    }
}
