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
import java.util.ArrayList;
import java.util.List;

/**
 * Manual, explicit-business-date triggers for development and testing: RECEIPT and NAV. They call the same services as
 * the scheduler (the scheduler itself needs no endpoint). Pricing/execution and daily-position triggers arrive with their
 * services in later milestones. Disable with fc.manual-endpoints.enabled=false (the controller is then not registered).
 * Every phase is idempotent, so a repeated POST is safe; a phase whose prerequisites are missing answers 409.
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
    @Operation(summary = "Generate NAV for the date from the previous trading day's NAV; never overwrites a posted NAV. "
            + "bootstrap, fluctuation and seed are optional simulation/testing controls (defaults come from configuration)")
    public PhaseResult nav(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                           @RequestParam(defaultValue = "false") boolean bootstrap,
                           @RequestParam(required = false) BigDecimal fluctuation,
                           @RequestParam(required = false) Long seed) {
        PhaseResult bootstrapResult = bootstrap ? navService.bootstrapPreviousDay(date) : null;
        PhaseResult result = navService.generateNav(date, fluctuation, seed);
        if (bootstrapResult == null) {
            return result;
        }
        List<String> messages = new ArrayList<>(result.messages());
        messages.add(1, "Bootstrap: " + bootstrapResult.counts().get("created") + " created, "
                + bootstrapResult.counts().get("alreadyExisting") + " already existing");
        return new PhaseResult(result.phase(), result.businessDate(), result.status(), result.counts(), messages);
    }
}
