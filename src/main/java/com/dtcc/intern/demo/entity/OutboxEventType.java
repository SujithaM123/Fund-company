package com.dtcc.intern.demo.entity;

/** FC_MESSAGE_OUTBOX_TBL.message_type values used by this application. */
public enum OutboxEventType {
    ACK,
    REJECTION,
    CONFIRMATION,
    RECON_RESULT
}
