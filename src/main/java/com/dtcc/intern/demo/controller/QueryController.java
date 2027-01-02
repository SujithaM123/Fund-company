package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.ConfirmationResponse;
import com.dtcc.intern.demo.dto.DailyPositionResponse;
import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.NavResponse;
import com.dtcc.intern.demo.dto.OrderResponse;
import com.dtcc.intern.demo.dto.OutboxResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.dto.PositionResponse;
import com.dtcc.intern.demo.dto.StatusHistoryResponse;
import com.dtcc.intern.demo.service.QueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Read-only inspection endpoints. Lists are paginated (page from 0, size 1-200) and filterable; nothing here mutates data. */
@RestController
@RequestMapping("/api/query")
@Tag(name = "Query (read-only)")
public class QueryController {

    private static final String DATE = "yyyy-MM-dd";

    private final QueryService queryService;

    public QueryController(QueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/orders")
    @Operation(summary = "List inbound orders (optionally by trade date and/or status), paginated")
    public PageResponse<OrderResponse> orders(@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate date,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        return queryService.orders(date, status, page, size);
    }

    @GetMapping("/orders/{referenceId}")
    @Operation(summary = "One order with all its details, found by reference id alone (404 if it does not exist)")
    public OrderResponse order(@PathVariable String referenceId) {
        return queryService.order(referenceId);
    }

    @GetMapping("/orders/{referenceId}/history")
    @Operation(summary = "Status history of one order (404 if the order does not exist)")
    public List<StatusHistoryResponse> history(@PathVariable String referenceId) {
        return queryService.history(referenceId);
    }

    @GetMapping("/confirmed-orders")
    @Operation(summary = "Confirmed orders with NAV, units, amount and (for exchanges) destination security, NAV and units; optional trade date and referenceId, paginated")
    public PageResponse<ConfirmationResponse> confirmedOrders(@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate date,
                                                              @RequestParam(required = false) String referenceId,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "50") int size) {
        return queryService.confirmedOrders(date, referenceId, page, size);
    }

    @GetMapping("/positions")
    @Operation(summary = "Current holdings per account and security; optional distAccId and securityId, paginated")
    public PageResponse<PositionResponse> positions(@RequestParam(required = false) String distAccId,
                                                    @RequestParam(required = false) String securityId,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "50") int size) {
        return queryService.positions(distAccId, securityId, page, size);
    }

    @GetMapping("/positions/daily")
    @Operation(summary = "Fund-level daily positions per security (opening, buy, sell, closing); optional business date and securityId, paginated")
    public PageResponse<DailyPositionResponse> dailyPositions(@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate date,
                                                              @RequestParam(required = false) String securityId,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "50") int size) {
        return queryService.dailyPositions(date, securityId, page, size);
    }

    @GetMapping("/nav")
    @Operation(summary = "NAV of every security for the date, or of one security when securityId is given")
    public List<NavResponse> nav(@RequestParam @DateTimeFormat(pattern = DATE) LocalDate date,
                                 @RequestParam(required = false) String securityId) {
        return queryService.nav(date, securityId);
    }

    @GetMapping("/inbox")
    @Operation(summary = "Incoming messages with processing status and, for order batches, the count of orders per order status")
    public PageResponse<InboxResponse> inbox(@RequestParam(required = false) String messageType,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "50") int size) {
        return queryService.inbox(messageType, status, page, size);
    }

    @GetMapping("/outbox")
    @Operation(summary = "Stored outgoing messages (ACK and REJECTION so far); delivery status stays PENDING in this phase")
    public PageResponse<OutboxResponse> outbox(@RequestParam(required = false) String messageType,
                                               @RequestParam(required = false) String deliveryStatus,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        return queryService.outbox(messageType, deliveryStatus, page, size);
    }
}
