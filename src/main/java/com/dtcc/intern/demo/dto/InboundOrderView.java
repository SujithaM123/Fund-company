package com.dtcc.intern.demo.dto;

import com.dtcc.intern.demo.entity.InboundOrderAmountChild;
import com.dtcc.intern.demo.entity.InboundOrderExchangeChild;
import com.dtcc.intern.demo.entity.InboundOrderMaster;
import com.dtcc.intern.demo.entity.InboundOrderSharesChild;

/**
 * Aggregate view of one inbound order: the master row plus exactly one typed child, depending
 * on order_type_code (section 4.1). Exactly one of amountChild/sharesChild/exchangeChild is
 * populated according to the order type; R03 (full liquidation) has none.
 */
public record InboundOrderView(
        InboundOrderMaster master,
        InboundOrderAmountChild amountChild,
        InboundOrderSharesChild sharesChild,
        InboundOrderExchangeChild exchangeChild
) {
}
