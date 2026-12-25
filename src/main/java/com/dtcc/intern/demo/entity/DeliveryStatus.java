package com.dtcc.intern.demo.entity;

/** FC_MESSAGE_OUTBOX_TBL.delivery_status. Only a future dispatcher may set SENT/FAILED after a real attempt. */
public enum DeliveryStatus {
    PENDING,
    SENT,
    FAILED
}
