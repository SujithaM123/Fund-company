package com.dtcc.intern.demo.entity;

/** FC_MESSAGE_INBOX_TBL.processing_status. PROCESSED means intake completed, not that all trades confirmed. */
public enum InboxStatus {
    RECEIVED,
    PROCESSING,
    PROCESSED,
    FAILED
}
