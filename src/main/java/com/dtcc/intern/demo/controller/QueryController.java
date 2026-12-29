package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.NavResponse;
import com.dtcc.intern.demo.dto.OrderResponse;
import com.dtcc.intern.demo.dto.OutboxResponse;
import com.dtcc.intern.demo.dto.PageResponse;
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
    @Operation(summary = "Inbound orders with their child data, filterable and paginated")
    public PageResponse<OrderResponse> orders(@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate date,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) String orderType,
                                              @RequestParam(required = false) String distAccId,
                                              @RequestParam(required = false) String securityId,
                                              @RequestParam(required = false) String messageId,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        return queryService.orders(date, status, orderType, distAccId, securityId, messageId, page, size);
    }

    @GetMapping("/orders/{referenceId}/history")
    @Operation(summary = "Status history of one order (404 if the order does not exist)")
    public List<StatusHistoryResponse> history(@PathVariable String referenceId) {
        return queryService.history(referenceId);
    }

    @GetMapping("/nav")
    @Operation(summary = "Stored NAV values, filterable by date and security")
    public PageResponse<NavResponse> nav(@RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate date,
                                         @RequestParam(required = false) String securityId,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "50") int size) {
        return queryService.nav(date, securityId, page, size);
    }

    @GetMapping("/inbox")
    @Operation(summary = "Incoming messages with processing status and, for order batches, the count of orders per order status")
    public PageResponse<InboxResponse> inbox(@RequestParam(required = false) String messageType,
                                             @RequestParam(required = false) String status,
                                             @RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate receivedDate,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "50") int size) {
        return queryService.inbox(messageType, status, receivedDate, page, size);
    }

    @GetMapping("/outbox")
    @Operation(summary = "Stored outgoing messages (ACK and REJECTION in milestone 1); delivery status stays PENDING in this phase")
    public PageResponse<OutboxResponse> outbox(@RequestParam(required = false) String messageType,
                                              @RequestParam(required = false) String deliveryStatus,
                                              @RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate createdFrom,
                                              @RequestParam(required = false) @DateTimeFormat(pattern = DATE) LocalDate createdTo,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        return queryService.outbox(messageType, deliveryStatus, createdFrom, createdTo, page, size);
    }
}
