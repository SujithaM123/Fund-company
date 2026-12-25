package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.service.ReceiptProcessingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Manual, explicit-business-date phase triggers for development and testing. They call the same
 * services as the scheduler. Disable with fc.manual-endpoints.enabled=false (the controller is then
 * not registered at all). Every phase is idempotent and lock-protected, so a repeated POST is safe;
 * a phase whose prerequisites are missing answers 409 and changes nothing.
 */

/**
 * Milestone 1: the only manual phase trigger is RECEIPT. The NAV, EXECUTE, DAILY and ALL triggers arrive with their
 * services in later milestones. Disable with fc.manual-endpoints.enabled=false. Idempotent and lock-protected.
 */
@RestController
@RequestMapping("/api/phases")
@Tag(name = "Phases (development/testing)")
@ConditionalOnProperty(name = "fc.manual-endpoints.enabled", havingValue = "true", matchIfMissing = true)
public class PhaseController {

    private final ReceiptProcessingService receiptProcessingService;

    public PhaseController(ReceiptProcessingService receiptProcessingService) {
        this.receiptProcessingService = receiptProcessingService;
    }

    @PostMapping("/receipt")
    @Operation(summary = "Receipt-validate every RECEIVED order of the trade date (ACK or rejection to the outbox); valid orders stop at WAITING_FOR_NAV")
    public PhaseResult receipt(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return receiptProcessingService.processTradeDate(date);
    }
}
