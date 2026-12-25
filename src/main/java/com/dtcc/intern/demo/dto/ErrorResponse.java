package com.dtcc.intern.demo.dto;

import java.time.Instant;

/** Uniform error body for every non-2xx REST response. */
public record ErrorResponse(Instant timestamp, int status, String error, String message) {
}
