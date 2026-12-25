package com.dtcc.intern.demo.entity;

/** FC_INBOUND_ORDERS_MASTER_TBL.status lifecycle (section 5.3 of the spec). */
public enum OrderStatus {
    RECEIVED,
    VALIDATED,
    WAITING_FOR_NAV,
    PRICED,
    CONFIRMED,
    REJECTED
}
