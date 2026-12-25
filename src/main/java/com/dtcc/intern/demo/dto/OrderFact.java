package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.OrderTypeCode;

import java.math.BigDecimal;

/**
 * Drools fact describing one inbound order and the shape of its children. Built by Java from
 * committed database rows; rules never touch the database. {@code stage} is RECEIPT or FINAL.
 * {@code shares} holds the R02 shares or the E01 source shares.
 */
public record OrderFact(
        String stage,
        String orderTypeCode,
        boolean validType,
        boolean duplicate,
        boolean hasAmountChild,
        boolean hasSharesChild,
        boolean hasExchangeChild,
        BigDecimal amount,
        String amountCurrency,
        BigDecimal shares,
        String sourceSecurityId,
        String destinationSecurityId
) {
    public static final String RECEIPT = "RECEIPT";
    public static final String FINAL = "FINAL";

    public static OrderFact from(String stage, InboundOrderView order, boolean duplicate) {
        String code = order.master().orderTypeCode();
        boolean validType = false;
        for (OrderTypeCode t : OrderTypeCode.values()) {
            if (t.name().equals(code)) {
                validType = true;
            }
        }
        BigDecimal shares = order.sharesChild() != null ? order.sharesChild().shares()
                : order.exchangeChild() != null ? order.exchangeChild().shares() : null;
        return new OrderFact(stage, code, validType, duplicate,
                order.amountChild() != null, order.sharesChild() != null, order.exchangeChild() != null,
                order.amountChild() != null ? order.amountChild().amount() : null,
                order.amountChild() != null ? order.amountChild().currencyCode() : null,
                shares, order.master().securityId(),
                order.exchangeChild() != null ? order.exchangeChild().destinationSecurityId() : null);
    }
}
