package com.dtcc.intern.demo.controller;

import com.dtcc.intern.demo.dto.InboxResponse;
import com.dtcc.intern.demo.dto.PageResponse;
import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.GlobalExceptionHandler;
import com.dtcc.intern.demo.exception.ResourceNotFoundException;
import com.dtcc.intern.demo.service.NavService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
    private NavService nav;
    private QueryService query;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        receipt = mock(ReceiptProcessingService.class);
        nav = mock(NavService.class);
        query = mock(QueryService.class);
        mvc = MockMvcBuilders.standaloneSetup(
                        new PhaseController(receipt, nav),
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
        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(status().isNotFound());   // later milestone
    }

    @Test
    void nav_passesFluctuationSeedAndBootstrap() throws Exception {
        when(nav.generateNav(eq(DATE), any(), any())).thenReturn(result("NAV", "COMPLETED"));
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17").param("bootstrap", "true")
                .param("fluctuation", "0").param("seed", "42")).andExpect(status().isOk());
        verify(nav).bootstrapPreviousDay(DATE);
        verify(nav).generateNav(DATE, new BigDecimal("0"), 42L);
    }

    @Test
    void nav_withoutBootstrap_doesNotBootstrap() throws Exception {
        when(nav.generateNav(eq(DATE), any(), any())).thenReturn(result("NAV", "COMPLETED"));
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17")).andExpect(status().isOk());
        verify(nav, never()).bootstrapPreviousDay(any());
    }

    @Test
    void weekendNav_is400() throws Exception {
        when(nav.generateNav(any(), any(), any())).thenThrow(new IllegalArgumentException("2026-12-19 is not a trading day"));
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-19"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("2026-12-19 is not a trading day"));
    }

    @Test
    void navQuery_bindsFiltersAndPaging() throws Exception {
        when(query.nav(any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17").param("securityId", "S1")).andExpect(status().isOk());
        verify(query).nav(DATE, "S1", 0, 50);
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
        when(query.orders(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 1, 20, 41));
        mvc.perform(get("/api/query/orders").param("date", "2026-12-17").param("status", "CONFIRMED").param("orderType", "P01")
                        .param("distAccId", "ACC1").param("securityId", "S1").param("messageId", "M1").param("page", "1").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1)).andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(41)).andExpect(jsonPath("$.totalPages").value(3));
        verify(query).orders(DATE, "CONFIRMED", "P01", "ACC1", "S1", "M1", 1, 20);
    }

    @Test
    void orders_defaultPaging_isPageZeroSizeFifty() throws Exception {
        when(query.orders(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/orders")).andExpect(status().isOk());
        verify(query).orders(null, null, null, null, null, null, 0, 50);
    }

    @Test
    void invalidPaging_is400() throws Exception {
        when(query.orders(any(), any(), any(), any(), any(), any(), anyInt(), anyInt())).thenThrow(new IllegalArgumentException("size too large"));
        mvc.perform(get("/api/query/orders").param("size", "500")).andExpect(status().isBadRequest());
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
        when(query.inbox("ORDER_BATCH", "PROCESSED", DATE, 0, 50)).thenReturn(PageResponse.of(List.of(message), 0, 50, 1));
        mvc.perform(get("/api/query/inbox").param("messageType", "ORDER_BATCH").param("status", "PROCESSED").param("receivedDate", "2026-12-17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].messageId").value("MSG001"))
                .andExpect(jsonPath("$.items[0].orderStatusCounts.CONFIRMED").value(5));
    }

    @Test
    void outbox_bindsFiltersAndDateRange() throws Exception {
        when(query.outbox(any(), any(), any(), any(), anyInt(), anyInt())).thenReturn(PageResponse.of(List.of(), 0, 50, 0));
        mvc.perform(get("/api/query/outbox").param("messageType", "ACK").param("deliveryStatus", "PENDING")
                .param("createdFrom", "2026-12-17").param("createdTo", "2026-12-18")).andExpect(status().isOk());
        verify(query).outbox("ACK", "PENDING", DATE, LocalDate.of(2026, 12, 18), 0, 50);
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
                .withBean(ReceiptProcessingService.class, () -> receipt).withBean(NavService.class, () -> nav);

        runner.run(context -> assertThat(context).hasSingleBean(PhaseController.class));
        runner.withPropertyValues("fc.manual-endpoints.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(PhaseController.class));
    }
}
