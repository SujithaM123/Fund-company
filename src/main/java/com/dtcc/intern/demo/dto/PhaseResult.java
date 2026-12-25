package com.dtcc.intern.demo.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Outcome of one processing phase. status is COMPLETED, PARTIAL (some orders failed technically
 * and remain retryable) or BLOCKED (a prerequisite is missing; nothing was changed by this phase).
 */
public record PhaseResult(String phase, LocalDate businessDate, String status, Map<String, Integer> counts,
                          List<String> messages) {

    public static final String COMPLETED = "COMPLETED";
    public static final String PARTIAL = "PARTIAL";
    public static final String BLOCKED = "BLOCKED";
}
