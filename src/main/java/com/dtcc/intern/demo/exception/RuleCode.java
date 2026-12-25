package com.dtcc.intern.demo.exception;

/**
 * Proposed rule codes for rejection reasons (section 5.2 of the spec). Stored as a structured
 * code alongside a readable reason in status history and outbox payloads. Provisional pending
 * alignment with the real FundLink contract.
 */
public enum RuleCode {
    FC_CONTRACT,
    FC_ACC_ACTIVE,
    FC_SEC_ACTIVE,
    FC_CCY_MATCH,
    FC_MIN_INV,
    FC_EX_DIFF_SEC,
    FC_EX_SAME_FAMILY,
    FC_EX_MIN_ACTUAL,
    FC_SHARES_ACTUAL,
    FC_VALUE_ACTUAL,
    FC_SHARES_POSITIVE,
    FC_PRECISION,
    FC_DUPLICATE
}
