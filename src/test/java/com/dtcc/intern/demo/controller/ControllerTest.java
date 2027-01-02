package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.NavResponse;
import com.dtcc.intern.demo.dto.OrderResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.GlobalExceptionHandler;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.exception.ResourceNotFoundException;
import com.dtcc.intern.demo.service.ExecutionService;
import com.dtcc.intern.demo.service.PositionService;
import com.dtcc.intern.demo.service.QueryService;
import com.dtcc.intern.demo.service.ReceiptProcessingService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** REST contract tests: status codes, parameter binding and error bodies, with mocked services. */
class ControllerTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);

    private ReceiptProcessingService receipt;
    private ExecutionService execution;
    private PositionService positions;
    private QueryService query;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        receipt = mock(ReceiptProcessingService.class);
        execution = mock(ExecutionService.class);
        positions = mock(PositionService.class);
        query = mock(QueryService.class);
        mvc = MockMvcBuilders.standaloneSetup(
                        new PhaseController(receipt, execution, positions),
                        new QueryController(query))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static PhaseResult result(String phase, String status) {
        return new PhaseResult(phase, DATE, status, Map.of("n", 1), List.of("msg"));
    }

    // ------------------------------------------------------------ phases

    @Test
    void receipt_returnsPhaseResult() throws Exception {
        when(receipt.processTradeDate(DATE)).thenReturn(result("RECEIPT", "COMPLETED"));
        mvc.perform(post("/api/phases/receipt").param("date", "2026-12-17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("RECEIPT"))
                .andExpect(jsonPath("$.businessDate").value("2026-12-17"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void phaseEndpoints_areOnlyPost() throws Exception {
        mvc.perform(get("/api/phases/receipt").param("date", "2026-12-17")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void missingOrMalformedDate_is400WithErrorBody() throws Exception {
        mvc.perform(post("/api/phases/receipt")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        mvc.perform(post("/api/phases/receipt").param("date", "17-12-2026")).andExpect(status().isBadRequest());
    }

    @Test
    void execute_returnsPhaseResult_andCallsTheExecutionService() throws Exception {
        when(execution.executeTradeDate(DATE)).thenReturn(new PhaseResult("EXECUTE", DATE, "COMPLETED",
                Map.of("confirmed", 2, "rejected", 1, "stillWaitingForNav", 0), List.of("2 confirmed, 1 rejected")));
        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(status().isOk())
                .andExpect(jsonPath("$.phase").value("EXECUTE")).andExpect(jsonPath("$.counts.confirmed").value(2))
                .andExpect(jsonPath("$.counts.rejected").value(1));
        verify(execution).executeTradeDate(DATE);
    }

    @Test
    void execute_isBlockedWith409_whileAnEarlierDateIsUnresolved() throws Exception {
        when(execution.executeTradeDate(DATE)).thenThrow(new PhaseBlockedException("1 order(s) on earlier trade dates are not yet CONFIRMED/REJECTED"));
        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void execute_requiresADate_andIsPostOnly() throws Exception {
        mvc.perform(post("/api/phases/execute")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/phases/execute").param("date", "2026-12-17")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void navEndpointIsGone_navIsOnlyQueriedNeverTriggeredOverHttp() throws Exception {
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17")).andExpect(status().isNotFound());
    }

    @Test
    void navQuery_bindsFiltersAndPaging() throws Exception {
        when(query.nav(any(), any())).thenReturn(List.of(new NavResponse("S1", DATE, new BigDecimal("10.500000"))));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17").param("securityId", "S1")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].securityId").value("S1")).andExpect(jsonPath("$[0].navDate").value("2026-12-17"))
                .andExpect(jsonPath("$[0].navValue").value(10.5));
        verify(query).nav(DATE, "S1");
    }

    @Test
    void navQuery_withoutSecurity_returnsAllOfTheDate_andDateIsRequired() throws Exception {
        when(query.nav(any(), any())).thenReturn(List.of());
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17")).andExpect(status().isOk());
        verify(query).nav(DATE, null);
        mvc.perform(get("/api/query/nav")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/query/nav").param("date", "17-12-2026")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'date'"));
    }

    @Test
    void phaseBlocked_is409_butAnIllegalStateException_isATechnical500WithoutDetails() throws Exception {
        when(receipt.processTradeDate(DATE)).thenThrow(new PhaseBlockedException("prerequisite missing"));
        mvc.perform(post("/api/phases/receipt").param("date", "2026-12-17")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("prerequisite missing"));
        org.mockito.Mockito.doThrow(new IllegalStateException("Order disappeared mid-run: internal")).when(receipt).processTradeDate(DATE);
        mvc.perform(post("/api/phases/receipt").param("date", "2026-12-17")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value(Matchers.not(Matchers.containsString("disappeared"))));
    }

    @Test
    void unexpectedTechnicalFailure_is500WithoutLeakingDetails() throws Exception {
        when(receipt.processTradeDate(DATE)).thenThrow(new RuntimeException("ORA-12345 secret internals"));
        mvc.perform(post("/api/phases/receipt").param("date", "2026-12-17"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value(Matchers.not(Matchers.containsString("ORA-"))));
    }

    // ------------------------------------------------------------ query

    @Test
    void orders_bindsFiltersAndPaging() throws Exception {
        when(query.orders(any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 1, 20, 41));
        mvc.perform(get("/api/query/orders").param("date", "2026-12-17").param("status", "CONFIRMED").param("page", "1").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(41)).andExpect(jsonPath("$.totalPages").value(3));
        verify(query).orders(DATE, "CONFIRMED", 1, 20);
    }

    @Test
    void orders_defaultPaging_isPageZeroSizeFifty() throws Exception {
        when(query.orders(any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/orders")).andExpect(status().isOk());
        verify(query).orders(null, null, 0, 50);
    }

    @Test
    void invalidPaging_is400() throws Exception {
        when(query.orders(any(), any(), anyInt(), anyInt())).thenThrow(new IllegalArgumentException("size too large"));
        mvc.perform(get("/api/query/orders").param("size", "500")).andExpect(status().isBadRequest());
    }

    @Test
    void orderByReferenceId_returnsTheOrder_and404WhenUnknown() throws Exception {
        when(query.order("R1")).thenReturn(new OrderResponse("R1", "MSG001", "B1", "P01", "ACC0122", "US0000000010", DATE,
                LocalDateTime.of(2026, 12, 17, 10, 0, 1), "WAITING_FOR_NAV", new BigDecimal("5000.0000"), "USD", null, null));
        mvc.perform(get("/api/query/orders/R1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceId").value("R1")).andExpect(jsonPath("$.status").value("WAITING_FOR_NAV"))
                .andExpect(jsonPath("$.amount").value(5000.0)).andExpect(jsonPath("$.tradeDate").value("2026-12-17"));
        when(query.order("NOPE")).thenThrow(new ResourceNotFoundException("Order not found: NOPE"));
        mvc.perform(get("/api/query/orders/NOPE")).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Order not found: NOPE"));
    }

    @Test
    void history_returns404ForMissingOrder() throws Exception {
        when(query.history("NOPE")).thenThrow(new ResourceNotFoundException("Order not found: NOPE"));
        mvc.perform(get("/api/query/orders/NOPE/history")).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void inbox_bindsFiltersAndShowsOrderStatusCounts() throws Exception {
        InboxResponse message = new InboxResponse("MSG001", "ORDER_BATCH", LocalDateTime.of(2026, 12, 17, 10, 0), "PROCESSED",
                Map.of("CONFIRMED", 5, "REJECTED", 1));
        when(query.inbox("ORDER_BATCH", "PROCESSED", 0, 50)).thenReturn(PageResponse.of(List.of(message), 0, 50, 1));
        mvc.perform(get("/api/query/inbox").param("messageType", "ORDER_BATCH").param("status", "PROCESSED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].messageId").value("MSG001"))
                .andExpect(jsonPath("$.items[0].orderStatusCounts.CONFIRMED").value(5));
    }

    @Test
    void outbox_bindsFilters() throws Exception {
        when(query.outbox(any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/outbox").param("messageType", "ACK").param("deliveryStatus", "PENDING")).andExpect(status().isOk());
        verify(query).outbox("ACK", "PENDING", 0, 50);
    }

    @Test
    void queryEndpoints_areReadOnly() throws Exception {
        for (String path : List.of("/api/query/orders", "/api/query/inbox", "/api/query/outbox", "/api/query/nav")) {
            mvc.perform(post(path)).andExpect(status().isMethodNotAllowed());
        }
    }

    // ------------------------------------------------------------ configurability

    @Test
    void manualEndpointsAreRegisteredByDefault_andCanBeDisabled() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(PhaseController.class)
                .withBean(ReceiptProcessingService.class, () -> receipt).withBean(ExecutionService.class, () -> execution)
                .withBean(PositionService.class, () -> positions);

        runner.run(context -> assertThat(context).hasSingleBean(PhaseController.class));
        runner.withPropertyValues("fc.manual-endpoints.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(PhaseController.class));
    }

    @Test
    void daily_passesInputCompleteFlag_andIsBlockedWithout() throws Exception {
        when(positions.generateDailyPositions(DATE, true)).thenReturn(result("DAILY", "COMPLETED"));
        when(positions.generateDailyPositions(DATE, false)).thenThrow(new com.dtcc.intern.demo.exception.PhaseBlockedException("completeness not confirmed"));
        mvc.perform(post("/api/phases/daily").param("date", "2026-12-17").param("inputComplete", "true")).andExpect(status().isOk());
        mvc.perform(post("/api/phases/daily").param("date", "2026-12-17")).andExpect(status().isConflict());
        mvc.perform(post("/api/phases/daily")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/phases/daily").param("date", "2026-12-17")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void dailyPositionsQuery_bindsFilters_andRejectsBadPaging() throws Exception {
        when(query.dailyPositions(any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/positions/daily").param("date", "2026-12-17").param("securityId", "S1")).andExpect(status().isOk());
        org.mockito.Mockito.verify(query).dailyPositions(DATE, "S1", 0, 50);
        when(query.dailyPositions(any(), any(), org.mockito.ArgumentMatchers.eq(0), org.mockito.ArgumentMatchers.eq(0)))
                .thenThrow(new IllegalArgumentException("bad paging"));
        mvc.perform(get("/api/query/positions/daily").param("size", "0")).andExpect(status().isBadRequest());
    }
}
