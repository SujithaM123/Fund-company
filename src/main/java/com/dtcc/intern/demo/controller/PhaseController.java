package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.service.NavService;
import com.dtcc.intern.demo.service.ReceiptProcessingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Manual, explicit-business-date phase triggers for development and testing. They call the same
 * services as the scheduler. Disable with fc.manual-endpoints.enabled=false (the controller is then
 * not registered at all). Every phase is idempotent and lock-protected, so a repeated POST is safe;
 * a phase whose prerequisites are missing answers 409 and changes nothing.
 */

/**
 * Manual phase triggers: RECEIPT (milestone 1) and NAV (milestone 2). The EXECUTE, DAILY and ALL triggers arrive with
 * their services in later milestones. Disable with fc.manual-endpoints.enabled=false. Idempotent and lock-protected.
 */
@RestController
@RequestMapping("/api/phases")
@Tag(name = "Phases (development/testing)")
@ConditionalOnProperty(name = "fc.manual-endpoints.enabled", havingValue = "true", matchIfMissing = true)
public class PhaseController {

    private final ReceiptProcessingService receiptProcessingService;
    private final NavService navService;

    public PhaseController(ReceiptProcessingService receiptProcessingService, NavService navService) {
        this.receiptProcessingService = receiptProcessingService;
        this.navService = navService;
    }

    @PostMapping("/receipt")
    @Operation(summary = "Receipt-validate every RECEIVED order of the trade date (ACK or rejection to the outbox); valid orders stop at WAITING_FOR_NAV")
    public PhaseResult receipt(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return receiptProcessingService.processTradeDate(date);
    }

    @PostMapping("/nav")
    @Operation(summary = "Generate NAV for the date from the previous trading day's NAV; never overwrites a posted NAV")
    public PhaseResult nav(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                           @RequestParam(defaultValue = "false") boolean bootstrap,
                           @RequestParam(required = false) BigDecimal fluctuation,
                           @RequestParam(required = false) Long seed) {
        if (bootstrap) {
            navService.bootstrapPreviousDay(date);
        }
        return navService.generateNav(date, fluctuation, seed);
    }
}
