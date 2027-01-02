package com.dtcc.intern.demo;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.scheduler.NavScheduler;
import com.dtcc.intern.demo.repository.PositionRepository;
import com.dtcc.intern.demo.service.ExecutionService;
import com.dtcc.intern.demo.service.NavService;
import com.dtcc.intern.demo.service.PositionService;
import com.dtcc.intern.demo.service.ReceiptProcessingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * MILESTONES 1-4 - receipt, NAV generation and scheduler, pricing, final validation and atomic execution (no daily positions, reconciliation, ActiveMQ or webhooks). Real-PostgreSQL workflow tests against a DISPOSABLE test database that already contains the 20 fc_
 * tables of the FINAL schema (see README). Before every test the data tables are emptied and the FINAL seed
 * script (db/02-postgresql-seed-...) is loaded again, so every test starts from exactly the office seed data:
 * 8 securities, 4 distributor accounts, 6 orders (17-digit references, trade date 2026-12-17), 3 positions,
 * 3 daily rows for 2026-12-16 and the MSG-RECON-001 snapshot.
 * Every test first DELETES ALL ROWS from the data tables, so these tests
 * run only when both are set, and they additionally refuse to run unless the database name contains "test":
 *
 *   FC_TEST_DB_URL, FC_TEST_DB_USER, FC_TEST_DB_PASSWORD   the disposable schema
 *   FC_TEST_DB_CONFIRM_DISPOSABLE=YES                       explicit confirmation that wiping it is fine
 *
 * They deliberately never read FC_DB_URL, so they cannot touch the development database.
 * They prove what mocks cannot: PostgreSQL locking, rollback of both exchange legs, concurrent
 * execution, concurrent creation of a new position, NUMERIC/DATE/TEXT handling, JPQL and native queries, schema validation and FK rules.
 */
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "FC_TEST_DB_CONFIRM_DISPOSABLE", matches = "YES")
@SpringBootTest(properties = {
        "spring.datasource.url=${FC_TEST_DB_URL}",
        "spring.datasource.username=${FC_TEST_DB_USER}",
        "spring.datasource.password=${FC_TEST_DB_PASSWORD}"
})
class PostgresWorkflowTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 17);          // Thursday
    private static final LocalDate PREVIOUS = LocalDate.of(2026, 12, 16);

    // Final seed identifiers (strings; the reference prefix 20261221 is NOT the trade date, which is 2026-12-17).
    private static final String A = "US0000000010";      // HDFC Large Cap Equity, FF001, minimum 1000, NAV 10 in the tests
    private static final String B = "US0000000028";      // HDFC Mid Cap Equity,   FF001, minimum 500,  bootstrap NAV 20
    private static final String C = "US0000000036";      // ICICI Core Bond,       FF002, minimum 2500, NAV 25 in the tests
    private static final String R1 = "20261221000000001";
    private static final String R2 = "20261221000000002";
    private static final String R3 = "20261221000000003";
    private static final String R4 = "20261221000000004";
    private static final String R5 = "20261221000000005";
    private static final String R6 = "20261221000000006";
    private static final int SECURITIES = 8;

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ReceiptProcessingService receipt;
    @Autowired
    private NavService navService;
    @Autowired
    private ExecutionService execution;
    @Autowired
    private PositionService positionService;
    @Autowired
    private com.dtcc.intern.demo.service.TradingCalendarService calendar;
    @Autowired
    private com.dtcc.intern.demo.repository.InboundOrderRepository orderRepository;
    @Autowired
    private com.dtcc.intern.demo.repository.ConfirmedOrderRepository confirmedRepository;
    @Autowired
    private com.dtcc.intern.demo.repository.MasterDataRepository masterRepository;
    @Autowired
    private org.springframework.transaction.support.TransactionTemplate txTemplate;
    @MockitoSpyBean
    private PositionRepository positionRepository;

    // ------------------------------------------------------------------ fixture

    @Value("${FC_TEST_DB_URL}")
    private String datasourceUrl;

    @BeforeEach
    void freshSchemaContents() {
        // Last line of defence before DELETE FROM: only a database whose name contains "test" may be wiped.
        assertThat(datasourceUrl.substring(datasourceUrl.lastIndexOf('/') + 1).toLowerCase())
                .as("refusing to wipe a database that is not named *test*").contains("test");
        for (String table : List.of("FC_message_outbox_tbl", "FC_order_status_history_tbl", "FC_confirmed_orders_exchange_child_tbl",
                "FC_confirmed_orders_master_tbl", "FC_recon_result_tbl", "FC_position_daily_position_tbl",
                "FC_inbound_fundlink_position_tbl", "FC_nav_tbl", "FC_position_master_tbl", "FC_inbound_orders_exchange_child_tbl",
                "FC_inbound_orders_shares_child_tbl", "FC_inbound_orders_amount_child_tbl", "FC_inbound_orders_master_tbl",
                "FC_message_inbox_tbl", "FC_security_tbl", "FC_distributor_account_tbl", "FC_fund_family_tbl", "FC_order_typ_tbl",
                "FC_currency_tbl")) {
            jdbc.update("DELETE FROM " + table);
        }
        loadFinalSeed();
    }

    /** Runs the unmodified final seed script (only its BEGIN/COMMIT lines are dropped; the datasource autocommits). */
    private void loadFinalSeed() {
        try (InputStream in = new ClassPathResource("db/02-postgresql-seed-REFERENCE-DO-NOT-AUTORUN.sql").getInputStream()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*(BEGIN|COMMIT);\\s*$", "");
            jdbc.execute((Connection connection) -> {
                ScriptUtils.executeSqlScript(connection, new EncodedResource(new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8)),
                        StandardCharsets.UTF_8));
                return null;
            });
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** For tests that need their own orders instead of the six seed orders. Seed master data, holdings and daily rows stay. */
    private void clearSeedOrders() {
        for (String table : List.of("FC_inbound_orders_exchange_child_tbl", "FC_inbound_orders_shares_child_tbl",
                "FC_inbound_orders_amount_child_tbl", "FC_inbound_orders_master_tbl")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    private void order(String ref, String type, String acc, String sec, String second, String third, int secondOfDay) {
        jdbc.update("INSERT INTO FC_inbound_orders_master_tbl (reference_id, message_id, batch_id, order_type_code, dist_acc_id, security_id, trade_date, received_at, status) "
                        + "VALUES (?,?,?,?,?,?,?,?,'RECEIVED')", ref, "MSG001", "BATCH001", type, acc, sec, DATE,
                Timestamp.valueOf("2026-12-17 10:00:" + String.format("%02d", secondOfDay)));
        switch (type) {
            case "P01", "R01" -> jdbc.update("INSERT INTO FC_inbound_orders_amount_child_tbl VALUES (?,?,'USD')", ref, new BigDecimal(second));
            case "R02" -> jdbc.update("INSERT INTO FC_inbound_orders_shares_child_tbl VALUES (?,?)", ref, new BigDecimal(second));
            case "E01" -> jdbc.update("INSERT INTO FC_inbound_orders_exchange_child_tbl VALUES (?,?,?)", ref, second, new BigDecimal(third));
            default -> { }
        }
    }

    /** The six-order acceptance scenario is the final seed itself (references ...001 to ...006), already loaded by the fixture. */
    private void acceptanceOrders() {
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl")).isEqualTo(6);
    }

    private String status(String ref) {
        return jdbc.queryForObject("SELECT status FROM FC_inbound_orders_master_tbl WHERE reference_id=?", String.class, ref);
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private int outbox(String type) {
        return count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE message_type=?", type);
    }

    private <T> List<T> inParallel(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                go.await();
                return task.call();
            }));
        }
        go.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();
        return results;
    }

    // ------------------------------------------------------------------ helpers

    private static final List<String> SEED_REFS = List.of(R1, R2, R3, R4, R5, R6);

    private List<String> historyOf(String ref) {
        return jdbc.queryForList("SELECT status FROM FC_order_status_history_tbl WHERE reference_id=? ORDER BY status_at, "
                + "CASE status WHEN 'RECEIVED' THEN 1 WHEN 'VALIDATED' THEN 2 WHEN 'WAITING_FOR_NAV' THEN 3 ELSE 4 END", String.class, ref);
    }

    private String remarks(String ref, String status) {
        return jdbc.queryForObject("SELECT remarks FROM FC_order_status_history_tbl WHERE reference_id=? AND status=?", String.class, ref, status);
    }

    /** Current units of an account/security, or null when the account has no position row. */
    private BigDecimal units(String acc, String sec) {
        List<BigDecimal> rows = jdbc.queryForList("SELECT current_units FROM FC_position_master_tbl WHERE dist_acc_id=? AND security_id=?",
                BigDecimal.class, acc, sec);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ------------------------------------------------------------------ the six seed orders

    @Test
    void sixSeedOrders_allFiveTypes_stopAtWaitingForNav_withAckOnly() {
        PhaseResult result = receipt.processTradeDate(DATE);

        assertThat(result.phase()).isEqualTo("RECEIPT");
        assertThat(result.status()).isEqualTo(PhaseResult.COMPLETED);
        assertThat(result.counts()).containsEntry("validated", 6).containsEntry("rejected", 0).containsEntry("skipped", 0);
        for (String ref : SEED_REFS) {
            assertThat(status(ref)).as(ref).isEqualTo("WAITING_FOR_NAV");
            assertThat(historyOf(ref)).as(ref).containsExactly("RECEIVED", "VALIDATED", "WAITING_FOR_NAV");
        }
        assertThat(outbox("ACK")).isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl")).as("nothing but ACKs").isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE delivery_status <> 'PENDING' OR retry_count <> 0")).isZero();
        assertThat(jdbc.queryForObject("SELECT processing_status FROM FC_message_inbox_tbl WHERE message_id='MSG001'", String.class)).isEqualTo("PROCESSED");
        assertThat(jdbc.queryForObject("SELECT processing_status FROM FC_message_inbox_tbl WHERE message_id='MSG-RECON-001'", String.class))
                .as("the position snapshot is not touched").isEqualTo("RECEIVED");
    }

    @Test
    void receiptStage_changesNothingBeyondStatusHistoryAndOutbox() {
        int positions = count("SELECT COUNT(*) FROM FC_position_master_tbl");
        BigDecimal units = jdbc.queryForObject("SELECT SUM(current_units) FROM FC_position_master_tbl", BigDecimal.class);

        receipt.processTradeDate(DATE);

        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_exchange_child_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_recon_result_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date=?", DATE)).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_position_master_tbl")).isEqualTo(positions);
        assertThat(jdbc.queryForObject("SELECT SUM(current_units) FROM FC_position_master_tbl", BigDecimal.class)).isEqualByComparingTo(units);
    }

    @Test
    void rerunningReceipt_changesNothing() {
        receipt.processTradeDate(DATE);
        int outboxBefore = count("SELECT COUNT(*) FROM FC_message_outbox_tbl");
        int historyBefore = count("SELECT COUNT(*) FROM FC_order_status_history_tbl");

        PhaseResult again = receipt.processTradeDate(DATE);

        assertThat(again.counts()).containsEntry("validated", 0).containsEntry("rejected", 0);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl")).isEqualTo(outboxBefore);
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl")).isEqualTo(historyBefore);
    }

    @Test
    void concurrentReceiptProcessing_acksTheOrderOnce() throws Exception {
        List<ReceiptProcessingService.Outcome> outcomes = inParallel(4, () -> receipt.processOrder(R1));

        assertThat(outcomes).filteredOn(o -> o == ReceiptProcessingService.Outcome.VALIDATED).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o == ReceiptProcessingService.Outcome.SKIPPED).hasSize(3);
        assertThat(outbox("ACK")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl WHERE reference_id=? AND status='RECEIVED'", R1)).isEqualTo(1);
    }

    @Test
    void outboxEventIds_areStableUniqueAndFitThirtyCharacters_andTheAckPayloadCarriesTheStoredTradeDate() {
        receipt.processTradeDate(DATE);

        assertThat(jdbc.queryForList("SELECT outbox_id FROM FC_message_outbox_tbl", String.class))
                .containsExactlyInAnyOrder("ACK-" + R1, "ACK-" + R2, "ACK-" + R3, "ACK-" + R4, "ACK-" + R5, "ACK-" + R6)
                .allSatisfy(id -> assertThat(id.length()).isLessThanOrEqualTo(30));
        String payload = jdbc.queryForObject("SELECT payload FROM FC_message_outbox_tbl WHERE outbox_id=?", String.class, "ACK-" + R1);
        assertThat(payload).contains("\"referenceId\":\"" + R1 + "\"").contains("\"tradeDate\":\"2026-12-17\"");   // not 2026-12-21
    }

    // ------------------------------------------------------------------ receipt rejections, every order type

    @Test
    void purchaseBelowMinimum_isRejected_withFcMinInv_andARejectionEventWithStageReceipt() {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "500", null, 1);                       // minimum 1000

        receipt.processTradeDate(DATE);

        assertThat(status(R1)).isEqualTo("REJECTED");
        assertThat(historyOf(R1)).containsExactly("RECEIVED", "REJECTED");
        assertThat(remarks(R1, "REJECTED")).startsWith("FC_MIN_INV");
        assertThat(outbox("REJECTION")).isEqualTo(1);
        assertThat(outbox("ACK")).isZero();
        assertThat(jdbc.queryForObject("SELECT payload FROM FC_message_outbox_tbl WHERE outbox_id=?", String.class, "REJ-" + R1))
                .contains("\"stage\":\"RECEIPT\"").contains("FC_MIN_INV");
        assertThat(units("ACC0122", A)).as("holdings untouched").isEqualByComparingTo("500");
    }

    @Test
    void redemptionsAndLiquidation_areNotHoldingsCheckedAtReceipt_theyWaitForNav() {
        clearSeedOrders();
        order(R1, "R01", "ACC0811", A, "999999", null, 1);                    // ACC0811 holds nothing; holdings are a post-NAV rule
        order(R2, "R02", "ACC0811", B, "999999", null, 2);
        order(R3, "R03", "ACC0811", C, null, null, 3);

        receipt.processTradeDate(DATE);

        for (String ref : List.of(R1, R2, R3)) {
            assertThat(status(ref)).as(ref).isEqualTo("WAITING_FOR_NAV");
        }
    }

    @Test
    void inactiveAccount_rejectsEveryTypeWithFcAccActive() {
        clearSeedOrders();
        jdbc.update("UPDATE FC_distributor_account_tbl SET is_active = 0 WHERE dist_acc_id = 'ACC0811'");
        order(R1, "P01", "ACC0811", A, "1000", null, 1);
        order(R2, "R01", "ACC0811", A, "100", null, 2);
        order(R3, "R02", "ACC0811", A, "5", null, 3);
        order(R4, "R03", "ACC0811", A, null, null, 4);
        order(R5, "E01", "ACC0811", A, B, "5", 5);

        receipt.processTradeDate(DATE);

        for (String ref : List.of(R1, R2, R3, R4, R5)) {
            assertThat(status(ref)).as(ref).isEqualTo("REJECTED");
            assertThat(remarks(ref, "REJECTED")).as(ref).startsWith("FC_ACC_ACTIVE");
        }
        assertThat(outbox("REJECTION")).isEqualTo(5);
    }

    @Test
    void inactiveSecurity_isRejectedWithFcSecActive() {
        clearSeedOrders();
        jdbc.update("UPDATE FC_security_tbl SET is_active = 0 WHERE security_id = ?", B);
        order(R1, "R02", "ACC0122", B, "10", null, 1);

        receipt.processTradeDate(DATE);

        assertThat(remarks(R1, "REJECTED")).startsWith("FC_SEC_ACTIVE");
    }

    @Test
    void orderCurrencyDifferentFromSecurityCurrency_isRejectedWithFcCcyMatch() {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "5000", null, 1);
        jdbc.update("UPDATE FC_inbound_orders_amount_child_tbl SET currency_code = 'EUR' WHERE reference_id = ?", R1);

        receipt.processTradeDate(DATE);

        assertThat(remarks(R1, "REJECTED")).startsWith("FC_CCY_MATCH");
    }

    @Test
    void exchangePairing_sameSecurityAndDifferentFamily_areRejected_validPairWaits() {
        clearSeedOrders();
        order(R1, "E01", "ACC0122", A, A, "10", 1);                           // same security
        order(R2, "E01", "ACC0122", A, C, "10", 2);                           // FF001 -> FF002
        order(R3, "E01", "ACC0122", A, B, "10", 3);                           // same family: valid at receipt

        receipt.processTradeDate(DATE);

        assertThat(remarks(R1, "REJECTED")).startsWith("FC_EX_DIFF_SEC");
        assertThat(remarks(R2, "REJECTED")).startsWith("FC_EX_SAME_FAMILY");
        assertThat(status(R3)).isEqualTo("WAITING_FOR_NAV");
    }

    @Test
    void alreadyConfirmedReference_isRejectedAsDuplicate() {
        jdbc.update("INSERT INTO FC_confirmed_orders_master_tbl (reference_id, order_type_code, nav, units, amount) VALUES (?, 'P01', 10, 1000, 10000)", R1);

        receipt.processTradeDate(DATE);

        assertThat(remarks(R1, "REJECTED")).startsWith("FC_DUPLICATE");
        assertThat(status(R2)).isEqualTo("WAITING_FOR_NAV");
    }

    @Test
    void messageOfTheWrongType_isRejectedAsContractViolation() {
        clearSeedOrders();
        jdbc.update("INSERT INTO FC_inbound_orders_master_tbl (reference_id, message_id, batch_id, order_type_code, dist_acc_id, security_id, trade_date, received_at, status) "
                + "VALUES (?, 'MSG-RECON-001', 'B1', 'R03', 'ACC0122', ?, ?, ?, 'RECEIVED')", R1, A, DATE, Timestamp.valueOf("2026-12-17 10:00:01"));

        receipt.processTradeDate(DATE);

        assertThat(remarks(R1, "REJECTED")).startsWith("FC_CONTRACT");
    }

    @Test
    void ordersOfAnotherTradeDate_areNotTouched() {
        jdbc.update("UPDATE FC_inbound_orders_master_tbl SET trade_date = ? WHERE reference_id = ?", PREVIOUS, R1);

        receipt.processTradeDate(DATE);

        assertThat(status(R1)).isEqualTo("RECEIVED");
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl WHERE reference_id=?", R1)).isZero();
    }

    // ------------------------------------------------------------------ Swagger / HTTP, end to end

    @Test
    void swaggerFlow_receiptEndpoint_thenQueryEndpoints() throws Exception {
        mvc.perform(post("/api/phases/receipt").param("date", "2026-12-17"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.phase").value("RECEIPT")).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.counts.validated").value(6)).andExpect(jsonPath("$.counts.rejected").value(0));

        mvc.perform(get("/api/query/orders").param("date", "2026-12-17").param("status", "WAITING_FOR_NAV"))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.items[0].referenceId").value(R1));
        mvc.perform(get("/api/query/orders/" + R1 + "/history"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$[*].status", contains("RECEIVED", "VALIDATED", "WAITING_FOR_NAV")));
        mvc.perform(get("/api/query/orders/NOPE/history")).andExpect(MockMvcResultMatchers.status().isNotFound());
        mvc.perform(get("/api/query/inbox").param("messageType", "ORDER_BATCH"))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.items[0].processingStatus").value("PROCESSED"))
                .andExpect(jsonPath("$.items[0].orderStatusCounts.WAITING_FOR_NAV").value(6));
        mvc.perform(get("/api/query/outbox").param("messageType", "ACK"))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.items[*].deliveryStatus", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.equalTo("PENDING"))));
        mvc.perform(post("/api/phases/receipt")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    // ------------------------------------------------------------------ order retrieval by reference id

    @Test
    void orderByReferenceId_returnsAllDetailsOfEveryOrderType_and404ForUnknown() throws Exception {
        receipt.processTradeDate(DATE);

        mvc.perform(get("/api/query/orders/" + R1)).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.referenceId").value(R1)).andExpect(jsonPath("$.messageId").value("MSG001"))
                .andExpect(jsonPath("$.orderTypeCode").value("P01")).andExpect(jsonPath("$.distAccId").value("ACC0122"))
                .andExpect(jsonPath("$.securityId").value(A)).andExpect(jsonPath("$.tradeDate").value("2026-12-17"))
                .andExpect(jsonPath("$.status").value("WAITING_FOR_NAV"))
                .andExpect(jsonPath("$.amount").value(10000.0)).andExpect(jsonPath("$.currencyCode").value("USD"));
        mvc.perform(get("/api/query/orders/" + R4)).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.orderTypeCode").value("R02")).andExpect(jsonPath("$.shares").value(75.5));
        mvc.perform(get("/api/query/orders/" + R6)).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.orderTypeCode").value("E01")).andExpect(jsonPath("$.destinationSecurityId").value(B))
                .andExpect(jsonPath("$.shares").value(30.0));
        mvc.perform(get("/api/query/orders/" + R5)).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.orderTypeCode").value("R03")).andExpect(jsonPath("$.amount").doesNotExist());
        mvc.perform(get("/api/query/orders/NOPE")).andExpect(MockMvcResultMatchers.status().isNotFound())
                .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.message").value("Order not found: NOPE"));
    }

    @Test
    void orderListing_dateAndStatusAreOptional_pagingHasDefaults_andBadInputIs400() throws Exception {
        mvc.perform(get("/api/query/orders")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.totalElements").value(6)).andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(50));
        mvc.perform(get("/api/query/orders").param("status", "RECEIVED")).andExpect(jsonPath("$.totalElements").value(6));
        mvc.perform(get("/api/query/orders").param("date", "2026-12-18")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/orders").param("date", "2026-12-17").param("status", "CONFIRMED")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/orders").param("size", "2")).andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.totalPages").value(3));
        mvc.perform(get("/api/query/orders").param("size", "500")).andExpect(MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(get("/api/query/orders").param("date", "17-12-2026")).andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'date'"));
    }

    @Test
    void inboxAndOutbox_filtersAndDefaults() throws Exception {
        receipt.processTradeDate(DATE);
        mvc.perform(get("/api/query/inbox")).andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/query/inbox").param("messageType", "POSITION_SNAPSHOT")).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/query/inbox").param("status", "PROCESSED")).andExpect(jsonPath("$.items[0].messageId").value("MSG001"));
        mvc.perform(get("/api/query/outbox")).andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.totalElements").value(6));
        mvc.perform(get("/api/query/outbox").param("messageType", "REJECTION")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/outbox").param("deliveryStatus", "PENDING")).andExpect(jsonPath("$.totalElements").value(6));
        mvc.perform(get("/api/query/outbox").param("deliveryStatus", "SENT")).andExpect(jsonPath("$.totalElements").value(0));
    }


    // ------------------------------------------------------------------ NAV: SQL-loaded history, generation, retrieval

    /** Initial NAV values are managed with SQL: this loads one NAV per security (A 10, B 20, C 25, the other five 10). */
    private void initialNav(LocalDate date) {
        for (String securityId : jdbc.queryForList("SELECT security_id FROM FC_security_tbl ORDER BY security_id", String.class)) {
            BigDecimal value = securityId.equals(B) ? new BigDecimal("20") : securityId.equals(C) ? new BigDecimal("25") : BigDecimal.TEN;
            setNav(date, securityId, value);
        }
    }

    private void setNav(LocalDate date, String securityId, BigDecimal value) {
        jdbc.update("DELETE FROM FC_nav_tbl WHERE security_id=? AND nav_date=?", securityId, date);
        jdbc.update("INSERT INTO FC_nav_tbl (security_id, nav_date, nav_value) VALUES (?,?,?)", securityId, date, value);
    }

    private BigDecimal confirmed(String ref, String column) {
        return jdbc.queryForObject("SELECT " + column + " FROM FC_confirmed_orders_master_tbl WHERE reference_id=?", BigDecimal.class, ref);
    }

    private NavScheduler schedulerAt(String utcInstant) {
        return new NavScheduler(navService, execution, Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC), "America/New_York");
    }

    @Test
    void navEndpointIsRemoved_andNavIsRetrievedWithGet() throws Exception {
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isNotFound());
        initialNav(PREVIOUS);
        schedulerAt("2026-12-17T21:00:00Z").run();

        mvc.perform(get("/api/query/nav").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.length()").value(SECURITIES)).andExpect(jsonPath("$[0].securityId").value(A));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-16").param("securityId", B)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].navValue").value(20.0));
        mvc.perform(get("/api/query/nav")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void scheduler_generatesNavFromThePreviousTradingDay_withinTheFluctuationRange_once_andNeverOverwrites() {
        schedulerAt("2026-12-17T21:00:00Z").run();      // 16:00 New York, but no NAV history has been loaded yet
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).as("no automatic bootstrap").isZero();

        initialNav(PREVIOUS);                            // initial NAV is loaded with SQL
        schedulerAt("2026-12-17T21:00:00Z").run();
        List<BigDecimal> previous = jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, PREVIOUS);
        List<BigDecimal> first = jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, DATE);
        assertThat(first).hasSize(SECURITIES);
        for (int i = 0; i < SECURITIES; i++) {
            assertThat(first.get(i)).isBetween(previous.get(i).multiply(new BigDecimal("0.90")), previous.get(i).multiply(new BigDecimal("1.10")));
        }

        schedulerAt("2026-12-17T21:00:05Z").run();      // restart / rerun: idempotent
        assertThat(jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, DATE))
                .containsExactlyElementsOf(first);
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).isEqualTo(2 * SECURITIES);
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status <> 'RECEIVED'")).as("no orders were received, so the scheduler had nothing to execute").isZero();
    }

    @Test
    void scheduler_onAWeekend_failsSafely_andCreatesNothing() {
        initialNav(PREVIOUS);
        schedulerAt("2026-12-19T21:00:00Z").run();       // Saturday: logged, not thrown
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl WHERE nav_date = ?", LocalDate.of(2026, 12, 19))).isZero();
    }

    @Test
    void navGeneration_neverOverwritesAndSkipsSecuritiesWithoutAPreviousNav() {
        setNav(PREVIOUS, A, BigDecimal.TEN);
        setNav(PREVIOUS, C, new BigDecimal("25"));       // the other six securities have no NAV history

        PhaseResult first = navService.generateNav(DATE, BigDecimal.ZERO, 1L);
        assertThat(first.counts()).containsEntry("generated", 2).containsEntry("skippedMissingPreviousNav", SECURITIES - 2);

        jdbc.update("UPDATE FC_nav_tbl SET nav_value = 99 WHERE security_id=? AND nav_date=?", A, DATE);
        PhaseResult second = navService.generateNav(DATE, new BigDecimal("0.10"), 5L);
        assertThat(second.counts()).containsEntry("generated", 0).containsEntry("alreadyExisting", 2);
        assertThat(jdbc.queryForObject("SELECT nav_value FROM FC_nav_tbl WHERE security_id=? AND nav_date=?", BigDecimal.class, A, DATE))
                .isEqualByComparingTo("99");
        // Monday's previous trading day is Friday, which has no NAV: everything is skipped.
        assertThat(navService.generateNav(LocalDate.of(2026, 12, 21), null, 7L).counts()).containsEntry("generated", 0);
    }

    // ------------------------------------------------------------------ Milestone 4: execution of the six seed orders

    @Test
    void executeEndpoint_seedScenario_fiveConfirmedOneRejected_positionsHistoryAndOutbox() throws Exception {
        initialNav(DATE);
        receipt.processTradeDate(DATE);

        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.phase").value("EXECUTE")).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.counts.confirmed").value(5)).andExpect(jsonPath("$.counts.rejected").value(1))
                .andExpect(jsonPath("$.counts.stillWaitingForNav").value(0));

        for (String ref : List.of(R1, R2, R3, R4, R5)) {
            assertThat(status(ref)).as(ref).isEqualTo("CONFIRMED");
        }
        assertThat(status(R6)).isEqualTo("REJECTED");
        assertThat(remarks(R6, "REJECTED")).startsWith("FC_SHARES_ACTUAL");        // R5 emptied the account's holding first
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(5);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_exchange_child_tbl")).isZero();

        // P01 10000/10 = 1000 units; P01 5000/25 = 200 (new position); R01 1200/10 = 120; R02 75.5 x 20 = 1510; R03 liquidates the remaining 30.
        assertThat(units("ACC0122", A)).isEqualByComparingTo("1500");
        assertThat(units("ACC0233", C)).isEqualByComparingTo("200");
        assertThat(units("ACC0576", A)).isEqualByComparingTo("0");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("124.5");
        assertThat(count("SELECT COUNT(*) FROM FC_position_master_tbl WHERE current_units < 0")).isZero();
        assertThat(confirmed(R1, "units")).isEqualByComparingTo("1000");
        assertThat(confirmed(R1, "amount")).isEqualByComparingTo("10000");
        assertThat(confirmed(R3, "units")).isEqualByComparingTo("120");
        assertThat(confirmed(R4, "amount")).isEqualByComparingTo("1510");
        assertThat(confirmed(R5, "units")).isEqualByComparingTo("30");
        assertThat(confirmed(R5, "amount")).isEqualByComparingTo("300");
        assertThat(confirmed(R1, "nav")).isEqualByComparingTo("10");

        assertThat(jdbc.queryForList("SELECT status FROM FC_order_status_history_tbl WHERE reference_id=? ORDER BY status_at, "
                + "CASE status WHEN 'RECEIVED' THEN 1 WHEN 'VALIDATED' THEN 2 WHEN 'WAITING_FOR_NAV' THEN 3 WHEN 'PRICED' THEN 4 ELSE 5 END", String.class, R1))
                .containsExactly("RECEIVED", "VALIDATED", "WAITING_FOR_NAV", "PRICED", "CONFIRMED");
        assertThat(outbox("ACK")).isEqualTo(6);
        assertThat(outbox("CONFIRMATION")).isEqualTo(5);
        assertThat(outbox("REJECTION")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE delivery_status <> 'PENDING' OR retry_count <> 0")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", DATE)).as("no daily positions in this milestone").isZero();
    }

    @Test
    void duplicateExecution_changesNothing() throws Exception {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        int outboxBefore = count("SELECT COUNT(*) FROM FC_message_outbox_tbl");
        int historyBefore = count("SELECT COUNT(*) FROM FC_order_status_history_tbl");

        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(jsonPath("$.counts.confirmed").value(0))
                .andExpect(jsonPath("$.counts.rejected").value(0));
        assertThat(execution.executeOrder(R1)).isEqualTo(ExecutionService.Outcome.SKIPPED);
        assertThat(execution.executeOrder(R6)).isEqualTo(ExecutionService.Outcome.SKIPPED);

        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl")).isEqualTo(outboxBefore);
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl")).isEqualTo(historyBefore);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(5);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("1500");
        assertThat(units("ACC0233", C)).isEqualByComparingTo("200");
    }

    @Test
    void executeBeforeReceipt_touchesNothing_becauseOnlyWaitingForNavOrdersAreEligible() {
        initialNav(DATE);
        PhaseResult result = execution.executeTradeDate(DATE);
        assertThat(result.counts()).containsEntry("confirmed", 0).containsEntry("rejected", 0);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
        assertThat(status(R1)).isEqualTo("RECEIVED");
    }

    // ------------------------------------------------------------------ pricing of every order type, with rounding

    @Test
    void allFourSingleLegOrderTypes_priceWithTheRoundingRules_atNav7() {
        clearSeedOrders();
        initialNav(DATE);
        setNav(DATE, A, new BigDecimal("7"));
        order("20261221000000301", "P01", "ACC0122", A, "10000", null, 1);    // 10000 / 7 = 1428.571428571... -> DOWN  1428.57142857
        order("20261221000000302", "R01", "ACC0122", A, "100", null, 2);      //   100 / 7 =   14.285714285... -> HALF_UP 14.28571429
        order("20261221000000303", "R02", "ACC0122", A, "10.5", null, 3);     // 10.5 x 7 = 73.5000
        order("20261221000000304", "R03", "ACC0122", A, null, null, 4);       // all remaining units x 7, HALF_UP at 4 decimals
        receipt.processTradeDate(DATE);

        PhaseResult result = execution.executeTradeDate(DATE);

        assertThat(result.counts()).containsEntry("confirmed", 4).containsEntry("rejected", 0);
        assertThat(confirmed("20261221000000301", "units")).isEqualByComparingTo("1428.57142857");
        assertThat(confirmed("20261221000000301", "amount")).isEqualByComparingTo("10000");
        assertThat(confirmed("20261221000000302", "units")).isEqualByComparingTo("14.28571429");
        assertThat(confirmed("20261221000000302", "amount")).isEqualByComparingTo("100");
        assertThat(confirmed("20261221000000303", "units")).isEqualByComparingTo("10.5");
        assertThat(confirmed("20261221000000303", "amount")).isEqualByComparingTo("73.5");
        // 500 + 1428.57142857 - 14.28571429 - 10.5 = 1903.78571428 units, x 7 = 13326.49999996 -> 13326.5000
        assertThat(confirmed("20261221000000304", "units")).isEqualByComparingTo("1903.78571428");
        assertThat(confirmed("20261221000000304", "amount")).isEqualByComparingTo("13326.5");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("0");
        assertThat(outbox("CONFIRMATION")).isEqualTo(4);
    }

    @Test
    void exchange_priceRoundsProceedsHalfUp_thenDestinationUnitsDown() {
        clearSeedOrders();
        initialNav(DATE);
        setNav(DATE, A, new BigDecimal("7"));
        setNav(DATE, B, new BigDecimal("3"));
        order(EX, "E01", "ACC0122", A, B, "100", 1);          // proceeds 700.0000; 700 / 3 = 233.333333333 -> DOWN 233.33333333
        receipt.processTradeDate(DATE);

        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.CONFIRMED);

        assertThat(confirmed(EX, "units")).isEqualByComparingTo("100");
        assertThat(confirmed(EX, "amount")).isEqualByComparingTo("700");
        assertThat(jdbc.queryForObject("SELECT destination_units FROM FC_confirmed_orders_exchange_child_tbl WHERE reference_id=?", BigDecimal.class, EX))
                .isEqualByComparingTo("233.33333333");
        assertThat(jdbc.queryForObject("SELECT destination_nav FROM FC_confirmed_orders_exchange_child_tbl WHERE reference_id=?", BigDecimal.class, EX))
                .isEqualByComparingTo("3");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("400");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("433.33333333");
    }

    // ------------------------------------------------------------------ insufficient holdings, never negative

    @Test
    void insufficientHoldings_areRejected_withoutAnyHoldingChange_forEveryRedemptionType() {
        clearSeedOrders();
        initialNav(DATE);
        order("20261221000000401", "R02", "ACC0122", A, "600", null, 1);      // holds 500 units
        order("20261221000000402", "R01", "ACC0122", B, "5000", null, 2);     // holds 200 units x 20 = 4000 < 5000
        order("20261221000000403", "R03", "ACC0233", A, null, null, 3);       // ACC0233 holds nothing
        receipt.processTradeDate(DATE);

        execution.executeTradeDate(DATE);

        for (String ref : List.of("20261221000000401", "20261221000000402", "20261221000000403")) {
            assertThat(status(ref)).as(ref).isIn("REJECTED");
        }
        assertThat(remarks("20261221000000401", "REJECTED")).startsWith("FC_SHARES_ACTUAL");
        assertThat(remarks("20261221000000402", "REJECTED")).startsWith("FC_VALUE_ACTUAL");
        assertThat(remarks("20261221000000403", "REJECTED")).startsWith("FC_SHARES_ACTUAL");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
        assertThat(units("ACC0233", A)).isNull();
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_position_master_tbl WHERE current_units < 0")).isZero();
        assertThat(outbox("REJECTION")).isEqualTo(3);
        assertThat(outbox("CONFIRMATION")).isZero();
    }

    @Test
    void twoRedemptionsOfTheSameHolding_theSecondSeesTheReducedBalance_andIsRejected() {
        clearSeedOrders();
        initialNav(DATE);
        order("20261221000000501", "R02", "ACC0122", A, "400", null, 1);
        order("20261221000000502", "R02", "ACC0122", A, "400", null, 2);      // only 100 left after the first
        receipt.processTradeDate(DATE);

        execution.executeTradeDate(DATE);

        assertThat(status("20261221000000501")).isEqualTo("CONFIRMED");
        assertThat(status("20261221000000502")).isEqualTo("REJECTED");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("100");
    }

    // ------------------------------------------------------------------ missing NAV

    @Test
    void missingNav_keepsTheOrderWaiting_untilNavExists_andIsNeverRejected() {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        receipt.processTradeDate(DATE);

        PhaseResult waiting = execution.executeTradeDate(DATE);
        assertThat(waiting.counts()).containsEntry("stillWaitingForNav", 1).containsEntry("confirmed", 0).containsEntry("rejected", 0);
        assertThat(status(R1)).isEqualTo("WAITING_FOR_NAV");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl WHERE reference_id=? AND status IN ('PRICED','CONFIRMED','REJECTED')", R1)).isZero();

        initialNav(PREVIOUS);
        schedulerAt("2026-12-17T21:00:00Z").run();       // the 4 PM scheduler produces today's NAV and then executes the waiting order
        assertThat(execution.executeTradeDate(DATE).counts()).as("already executed by the scheduler: no duplicate").containsEntry("confirmed", 0);
        assertThat(status(R1)).isEqualTo("CONFIRMED");
    }

    @Test
    void exchangeWithoutDestinationNav_staysWaiting_andMovesNothing() {
        clearSeedOrders();
        setNav(DATE, A, BigDecimal.TEN);                  // source NAV only
        order(EX, "E01", "ACC0122", A, B, "60", 1);
        receipt.processTradeDate(DATE);

        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.WAITING_FOR_NAV);

        assertThat(status(EX)).isEqualTo("WAITING_FOR_NAV");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
    }

    // ------------------------------------------------------------------ concurrency and duplicates

    @Test
    void concurrentExecutionOfTheSameOrder_confirmsItExactlyOnce() throws Exception {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        receipt.processTradeDate(DATE);
        initialNav(DATE);

        List<ExecutionService.Outcome> outcomes = inParallel(4, () -> execution.executeOrder(R1));

        assertThat(outcomes).filteredOn(o -> o == ExecutionService.Outcome.CONFIRMED).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o == ExecutionService.Outcome.SKIPPED).hasSize(3);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("1500");           // credited once, not four times
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(1);
        assertThat(outbox("CONFIRMATION")).isEqualTo(1);
    }

    @Test
    void twoOrdersCreatingTheSameNewPositionAtOnce_bothSucceedAndTheUnitsAdd() throws Exception {
        clearSeedOrders();
        order("20261221000000101", "P01", "ACC0233", C, "2500", null, 1);
        order("20261221000000102", "P01", "ACC0233", C, "2500", null, 2);
        receipt.processTradeDate(DATE);
        initialNav(DATE);
        assertThat(units("ACC0233", C)).isNull();                                 // no position row yet

        List<String> refs = List.of("20261221000000101", "20261221000000102");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<ExecutionService.Outcome>> futures = new ArrayList<>();
        for (String ref : refs) {
            futures.add(pool.submit(() -> {
                go.await();
                return execution.executeOrder(ref);
            }));
        }
        go.countDown();
        for (Future<ExecutionService.Outcome> f : futures) {
            assertThat(f.get()).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        }
        pool.shutdown();

        assertThat(units("ACC0233", C)).isEqualByComparingTo("200");              // 100 + 100
        assertThat(count("SELECT COUNT(*) FROM FC_position_master_tbl WHERE dist_acc_id='ACC0233' AND security_id=?", C)).isEqualTo(1);
    }

    @Test
    void concurrentRedemptionsOfOneHolding_neverOverdrawIt() throws Exception {
        clearSeedOrders();
        for (int i = 1; i <= 4; i++) {
            order("2026122100000060" + i, "R02", "ACC0122", A, "300", null, i);     // 4 x 300 against 500 held
        }
        receipt.processTradeDate(DATE);
        initialNav(DATE);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<ExecutionService.Outcome>> futures = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            String ref = "2026122100000060" + i;
            futures.add(pool.submit(() -> {
                go.await();
                return execution.executeOrder(ref);
            }));
        }
        go.countDown();
        List<ExecutionService.Outcome> outcomes = new ArrayList<>();
        for (Future<ExecutionService.Outcome> f : futures) {
            outcomes.add(f.get());
        }
        pool.shutdown();

        assertThat(outcomes).filteredOn(o -> o == ExecutionService.Outcome.CONFIRMED).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o == ExecutionService.Outcome.REJECTED).hasSize(3);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("200");
    }

    // ------------------------------------------------------------------ exchange: success, failure, rollback

    private static final String EX = "20261221000000201";

    private void prepareExchange(String ref, String shares) {
        clearSeedOrders();
        order(ref, "E01", "ACC0122", A, B, shares, 1);
        receipt.processTradeDate(DATE);
        initialNav(DATE);
    }

    @Test
    void exchangeSuccess_movesBothLegsAtomically_andStoresTheDestinationSide() {
        prepareExchange(EX, "60");     // 60 x 10 = 600 proceeds >= 500 minimum; destination NAV 20 -> 30 units

        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.CONFIRMED);

        assertThat(units("ACC0122", A)).isEqualByComparingTo("440");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("230");
        assertThat(confirmed(EX, "amount")).isEqualByComparingTo("600");
        assertThat(jdbc.queryForObject("SELECT destination_units FROM FC_confirmed_orders_exchange_child_tbl WHERE reference_id=?", BigDecimal.class, EX))
                .isEqualByComparingTo("30");
        assertThat(status(EX)).isEqualTo("CONFIRMED");
        assertThat(outbox("CONFIRMATION")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payload FROM FC_message_outbox_tbl WHERE message_type='CONFIRMATION'", String.class))
                .contains("\"destinationSecurityId\":\"" + B + "\"").contains("\"destinationUnits\":30");
    }

    @Test
    void exchangeDestinationLegFailure_rollsBackTheSourceDebitConfirmationHistoryAndOutbox_andRetrySucceeds() {
        prepareExchange(EX, "60");
        int historyBefore = count("SELECT COUNT(*) FROM FC_order_status_history_tbl");
        int outboxBefore = count("SELECT COUNT(*) FROM FC_message_outbox_tbl");
        doThrow(new IllegalStateException("simulated destination failure"))
                .when(positionRepository).applyDelta(eq("ACC0122"), eq(B), any());

        assertThatThrownBy(() -> execution.executeOrder(EX)).isInstanceOf(IllegalStateException.class);

        assertThat(units("ACC0122", A)).as("source debit rolled back").isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_exchange_child_tbl")).isZero();
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl")).isEqualTo(historyBefore);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl")).isEqualTo(outboxBefore);
        assertThat(status(EX)).as("retryable, not rejected").isEqualTo("WAITING_FOR_NAV");

        reset(positionRepository);                                            // failure cleared: safe reprocessing
        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.CONFIRMED);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("440");       // debited once, not twice
        assertThat(units("ACC0122", B)).isEqualByComparingTo("230");
    }

    @Test
    void technicalFailureDuringTheDay_leavesTheOrderRetryable_andTheOthersStillRun() {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        order(R2, "P01", "ACC0233", C, "5000", null, 2);
        receipt.processTradeDate(DATE);
        initialNav(DATE);
        doThrow(new IllegalStateException("simulated failure")).when(positionRepository).applyDelta(eq("ACC0122"), eq(A), any());

        PhaseResult result = execution.executeTradeDate(DATE);

        assertThat(result.status()).isEqualTo(PhaseResult.PARTIAL);
        assertThat(result.counts()).containsEntry("confirmed", 1).containsEntry("failed", 1);
        assertThat(status(R1)).isEqualTo("WAITING_FOR_NAV");
        assertThat(status(R2)).isEqualTo("CONFIRMED");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        reset(positionRepository);
        assertThat(execution.executeTradeDate(DATE).counts()).containsEntry("confirmed", 1);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("1500");
    }

    @Test
    void exchangeBelowDestinationMinimum_isRejectedAndChangesNoHolding() {
        prepareExchange(EX, "30");     // proceeds 300 < destination minimum 500

        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.REJECTED);

        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
        assertThat(remarks(EX, "REJECTED")).startsWith("FC_EX_MIN_ACTUAL");
        assertThat(outbox("REJECTION")).isEqualTo(1);
    }

    @Test
    void exchangeOfMoreSharesThanHeld_isRejected_withoutPartialLegs() {
        prepareExchange(EX, "800");

        assertThat(execution.executeOrder(EX)).isEqualTo(ExecutionService.Outcome.REJECTED);

        assertThat(remarks(EX, "REJECTED")).startsWith("FC_SHARES_ACTUAL");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_exchange_child_tbl")).isZero();
    }

    // ------------------------------------------------------------------ ordering across trade dates

    @Test
    void laterDateIsBlockedWith409_whileAnEarlierDateHasUnresolvedOrders() throws Exception {
        jdbc.update("INSERT INTO FC_inbound_orders_master_tbl (reference_id, message_id, batch_id, order_type_code, dist_acc_id, security_id, trade_date, received_at, status) "
                + "VALUES ('OLD1','MSG001','B0','P01','ACC0122',?,?,?,'WAITING_FOR_NAV')", A, PREVIOUS,
                Timestamp.valueOf("2026-12-16 10:00:00"));
        jdbc.update("INSERT INTO FC_inbound_orders_amount_child_tbl VALUES ('OLD1',5000,'USD')");

        assertThatThrownBy(() -> execution.executeTradeDate(DATE)).isInstanceOf(PhaseBlockedException.class);
        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isConflict());
        mvc.perform(post("/api/phases/execute")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    // ------------------------------------------------------------------ final seed, identifiers, message_id

    @Test
    void finalSeed_isExactlyWhatTheOfficeScriptsCreate_andTheIntegrationChecksScriptPasses() throws Exception {
        assertThat(count("SELECT COUNT(*) FROM FC_security_tbl")).isEqualTo(8);
        assertThat(jdbc.queryForList("SELECT dist_acc_id FROM FC_distributor_account_tbl ORDER BY dist_acc_id", String.class))
                .containsExactly("ACC0122", "ACC0233", "ACC0576", "ACC0811");
        assertThat(jdbc.queryForList("SELECT reference_id FROM FC_inbound_orders_master_tbl ORDER BY reference_id", String.class)).containsExactlyElementsOf(SEED_REFS);
        assertThat(jdbc.queryForList("SELECT DISTINCT trade_date FROM FC_inbound_orders_master_tbl", LocalDate.class)).containsExactly(DATE);
        try (InputStream in = new ClassPathResource("db/03-postgresql-integration-checks-REFERENCE-DO-NOT-AUTORUN.sql").getInputStream()) {
            String script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher block = Pattern.compile("(?s)DO \\$\\$.*?END \\$\\$").matcher(script);
            assertThat(block.find()).isTrue();
            jdbc.execute(block.group());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void messageIdsUpTo60CharactersAreAccepted_andSixtyOneIsRejectedByTheDatabase() {
        String id60 = "M".repeat(60);
        jdbc.update("INSERT INTO FC_message_inbox_tbl (message_id, message_type, received_at, processing_status) VALUES (?, 'ORDER_BATCH', ?, 'RECEIVED')",
                id60, Timestamp.valueOf("2026-12-17 11:00:00"));
        jdbc.update("INSERT INTO FC_inbound_orders_master_tbl (reference_id, message_id, batch_id, order_type_code, dist_acc_id, security_id, trade_date, received_at, status) "
                + "VALUES ('20261221000000901', ?, 'B9', 'R03', 'ACC0811', ?, ?, ?, 'RECEIVED')", id60, A, DATE, Timestamp.valueOf("2026-12-17 11:00:01"));

        PhaseResult result = receipt.processTradeDate(DATE);

        assertThat(result.counts()).containsEntry("validated", 7);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM FC_message_inbox_tbl WHERE message_id=?", String.class, id60)).isEqualTo("PROCESSED");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO FC_message_inbox_tbl (message_id, message_type, received_at, processing_status) VALUES (?, 'ORDER_BATCH', ?, 'RECEIVED')",
                "M".repeat(61), Timestamp.valueOf("2026-12-17 11:00:00"))).isInstanceOf(DataIntegrityViolationException.class);
    }

    // ------------------------------------------------------------------ scheduled NAV -> execution workflow and query endpoints

    private List<String> navValues(LocalDate date) {
        return jdbc.queryForList("SELECT nav_value::text FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", String.class, date);
    }

    @Test
    void scheduledWorkflow_generatesNav_thenExecutesEveryWaitingOrder_andARerunChangesNothing() {
        initialNav(PREVIOUS);
        receipt.processTradeDate(DATE);                                       // six seed orders now WAITING_FOR_NAV
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status = 'WAITING_FOR_NAV'")).isEqualTo(6);

        schedulerAt("2026-12-17T21:00:00Z").run();                            // 16:00 New York: NAV first, then execution

        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl WHERE nav_date = ?", DATE)).isEqualTo(SECURITIES);
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status = 'WAITING_FOR_NAV'")).isZero();
        long confirmedCount = count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status = 'CONFIRMED'");
        long rejectedCount = count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status = 'REJECTED'");
        assertThat(confirmedCount + rejectedCount).isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(confirmedCount);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE message_type = 'CONFIRMATION'")).isEqualTo(confirmedCount);
        assertThat(count("SELECT COUNT(*) FROM FC_position_master_tbl WHERE current_units < 0")).isZero();
        assertThat(confirmedCount).as("R1-R5 are valid for any NAV in the +-10% range").isGreaterThanOrEqualTo(5);

        List<String> nav = navValues(DATE);
        List<String> holdings = jdbc.queryForList("SELECT dist_acc_id||'/'||security_id||'='||current_units FROM FC_position_master_tbl ORDER BY 1", String.class);
        schedulerAt("2026-12-17T21:00:05Z").run();                            // rerun / restart at 16:00:05

        assertThat(navValues(DATE)).isEqualTo(nav);
        assertThat(jdbc.queryForList("SELECT dist_acc_id||'/'||security_id||'='||current_units FROM FC_position_master_tbl ORDER BY 1", String.class)).isEqualTo(holdings);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(confirmedCount);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE message_type = 'CONFIRMATION'")).isEqualTo(confirmedCount);
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl WHERE status = 'CONFIRMED'")).isEqualTo(confirmedCount);
    }

    @Test
    void scheduledWorkflow_missingNavLeavesOrdersWaiting_andALaterRunCompletesThem() {
        setNav(PREVIOUS, A, BigDecimal.TEN);                                  // only security A has NAV history
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        order(R2, "P01", "ACC0233", C, "5000", null, 2);
        receipt.processTradeDate(DATE);

        schedulerAt("2026-12-17T21:00:00Z").run();
        assertThat(status(R1)).isEqualTo("CONFIRMED");
        assertThat(status(R2)).as("no NAV for C yet").isEqualTo("WAITING_FOR_NAV");
        assertThat(units("ACC0233", C)).isNull();
        BigDecimal navA = jdbc.queryForObject("SELECT nav_value FROM FC_nav_tbl WHERE security_id=? AND nav_date=?", BigDecimal.class, A, DATE);

        setNav(PREVIOUS, C, new BigDecimal("25"));                            // history for C arrives later
        schedulerAt("2026-12-17T21:30:00Z").run();
        assertThat(status(R2)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT nav_value FROM FC_nav_tbl WHERE security_id=? AND nav_date=?", BigDecimal.class, A, DATE))
                .as("A's posted NAV is never overwritten").isEqualByComparingTo(navA);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(2);
    }

    @Test
    void scheduledWorkflow_onANonTradingDay_executesNothing() {
        initialNav(PREVIOUS);
        receipt.processTradeDate(DATE);
        schedulerAt("2026-12-19T21:00:00Z").run();                            // Saturday
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status = 'WAITING_FOR_NAV'")).isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();
    }

    @Test
    void scheduledWorkflow_rollsBackAFailedOrder_andTheManualEndpointRecoversIt() throws Exception {
        clearSeedOrders();
        initialNav(PREVIOUS);
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        receipt.processTradeDate(DATE);
        org.mockito.Mockito.doThrow(new IllegalStateException("simulated database failure")).doCallRealMethod()
                .when(positionRepository).applyDelta(any(), any(), any());

        schedulerAt("2026-12-17T21:00:00Z").run();                            // technical failure is logged, not thrown
        assertThat(status(R1)).isEqualTo("WAITING_FOR_NAV");
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isZero();

        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.counts.confirmed").value(1));
        assertThat(status(R1)).isEqualTo("CONFIRMED");
    }

    @Test
    void confirmedOrdersEndpoint_filtersPagesAndShowsExchangeDestination() throws Exception {
        clearSeedOrders();
        initialNav(DATE);
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        order(EX, "E01", "ACC0122", A, B, "60", 2);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        mvc.perform(get("/api/query/confirmed-orders")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get("/api/query/confirmed-orders").param("date", "2026-12-17")).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/query/confirmed-orders").param("date", "2026-12-18")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/confirmed-orders").param("referenceId", EX))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].referenceId").value(EX)).andExpect(jsonPath("$.items[0].orderTypeCode").value("E01"))
                .andExpect(jsonPath("$.items[0].tradeDate").value("2026-12-17")).andExpect(jsonPath("$.items[0].distAccId").value("ACC0122"))
                .andExpect(jsonPath("$.items[0].securityId").value(A)).andExpect(jsonPath("$.items[0].nav").value(10.0))
                .andExpect(jsonPath("$.items[0].units").value(60.0)).andExpect(jsonPath("$.items[0].amount").value(600.0))
                .andExpect(jsonPath("$.items[0].destinationSecurityId").value(B)).andExpect(jsonPath("$.items[0].destinationNav").value(20.0))
                .andExpect(jsonPath("$.items[0].destinationUnits").value(30.0));
        mvc.perform(get("/api/query/confirmed-orders").param("referenceId", R1))
                .andExpect(jsonPath("$.items[0].destinationSecurityId").doesNotExist()).andExpect(jsonPath("$.items[0].destinationNav").doesNotExist());
        mvc.perform(get("/api/query/confirmed-orders").param("referenceId", "NOPE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/confirmed-orders").param("size", "1").param("page", "1"))
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.items[0].referenceId").value(EX));
        mvc.perform(get("/api/query/confirmed-orders").param("size", "0")).andExpect(MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(get("/api/query/confirmed-orders").param("date", "17-12-2026")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void positionsEndpoint_filtersByAccountAndSecurity_andPages() throws Exception {
        mvc.perform(get("/api/query/positions")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.items[0].distAccId").value("ACC0122"))
                .andExpect(jsonPath("$.items[0].securityId").value(A)).andExpect(jsonPath("$.items[0].currentUnits").value(500.0));
        mvc.perform(get("/api/query/positions").param("distAccId", "ACC0122")).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/query/positions").param("securityId", A)).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/query/positions").param("distAccId", "ACC0576").param("securityId", A))
                .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].currentUnits").value(150.0));
        mvc.perform(get("/api/query/positions").param("distAccId", "NOPE")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/query/positions").param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/query/positions").param("page", "-1")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    // ------------------------------------------------------------------ order-specific JSON: optional fields are omitted, never null

    private String json(String url, String... params) throws Exception {
        var req = get(url);
        for (int i = 0; i < params.length; i += 2) {
            req = req.param(params[i], params[i + 1]);
        }
        return mvc.perform(req).andExpect(MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static void hasKeys(String body, String... keys) {
        for (String k : keys) {
            assertThat(body).as("present: " + k).contains("\"" + k + "\":");
        }
    }

    private static void lacksKeys(String body, String... keys) {
        for (String k : keys) {
            assertThat(body).as("absent: " + k).doesNotContain("\"" + k + "\"");
        }
        assertThat(body).as("no null values").doesNotContain(":null");
    }

    @Test
    void orderAndConfirmationJson_containOnlyTheFieldsOfTheirOrderType_forAllFiveOrderTypes() throws Exception {
        clearSeedOrders();
        initialNav(DATE);
        String p01 = "20261221000000301", r01 = "20261221000000302", r02 = "20261221000000303", r03 = "20261221000000304";
        order(EX, "E01", "ACC0122", A, B, "60", 1);
        order(p01, "P01", "ACC0122", A, "10000", null, 2);
        order(r01, "R01", "ACC0122", A, "100", null, 3);
        order(r02, "R02", "ACC0122", B, "10", null, 4);
        order(r03, "R03", "ACC0122", B, "0", null, 5);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        for (String ref : List.of(EX, p01, r01, r02, r03)) {
            assertThat(status(ref)).as(ref).isEqualTo("CONFIRMED");
        }

        // inbound orders
        String body = json("/api/query/orders/" + p01);
        hasKeys(body, "referenceId", "orderTypeCode", "distAccId", "securityId", "tradeDate", "status", "amount", "currencyCode");
        lacksKeys(body, "shares", "destinationSecurityId");
        body = json("/api/query/orders/" + r01);
        hasKeys(body, "amount", "currencyCode");
        lacksKeys(body, "shares", "destinationSecurityId");
        body = json("/api/query/orders/" + r02);
        hasKeys(body, "shares");
        lacksKeys(body, "amount", "currencyCode", "destinationSecurityId");
        body = json("/api/query/orders/" + r03);
        hasKeys(body, "referenceId", "orderTypeCode", "status");
        lacksKeys(body, "amount", "currencyCode", "shares", "destinationSecurityId");
        body = json("/api/query/orders/" + EX);
        hasKeys(body, "shares", "destinationSecurityId");
        lacksKeys(body, "amount", "currencyCode");
        lacksKeys(json("/api/query/orders", "date", "2026-12-17", "status", "CONFIRMED").replace("\"amount\"", "").replace("\"currencyCode\"", "")
                .replace("\"shares\"", "").replace("\"destinationSecurityId\"", ""));     // the list has no nulls either

        // confirmations: nav, units and amount always; destination fields only for the exchange
        for (String ref : List.of(p01, r01, r02, r03)) {
            body = json("/api/query/confirmed-orders", "referenceId", ref);
            hasKeys(body, "nav", "units", "amount", "confirmedAt", "tradeDate");
            lacksKeys(body, "destinationSecurityId", "destinationNav", "destinationUnits");
        }
        body = json("/api/query/confirmed-orders", "referenceId", EX);
        hasKeys(body, "nav", "units", "amount", "destinationSecurityId", "destinationNav", "destinationUnits");
    }

    @Test
    void outboxPayloadContracts_carryReferenceAccountSecurityOrderAndTradeDate_forAckRejectionAndConfirmation() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        String common = "\"eventId\"|\"eventType\"|\"referenceId\"|\"batchId\"|\"messageId\"|\"orderTypeCode\"|\"distAccId\"|\"securityId\"|\"tradeDate\"|\"status\"";
        for (String type : List.of("ACK", "REJECTION", "CONFIRMATION")) {
            List<String> payloads = jdbc.queryForList("SELECT payload FROM FC_message_outbox_tbl WHERE message_type=?", String.class, type);
            assertThat(payloads).as(type).isNotEmpty();
            for (String p : payloads) {
                for (String key : common.split("[|]")) {
                    assertThat(p).as(type + " has " + key).contains(key + ":");
                }
                assertThat(p).as(type).contains("\"eventType\":\"" + type + "\"");
            }
        }
        assertThat(jdbc.queryForList("SELECT payload FROM FC_message_outbox_tbl WHERE message_type='REJECTION'", String.class).get(0))
                .contains("\"stage\":").contains("\"errorCode\":").contains("\"reason\":");
        for (String p : jdbc.queryForList("SELECT payload FROM FC_message_outbox_tbl WHERE message_type='CONFIRMATION'", String.class)) {
            assertThat(p).contains("\"nav\":").contains("\"units\":").contains("\"amount\":").doesNotContain(":null");
        }
    }

    // ------------------------------------------------------------------ Stage 2: daily positions (fund/security level)

    // The final seed already holds the baseline daily rows of 2026-12-16 (A 650, B 200, C 0), matching the seeded holdings.

    private BigDecimal daily(LocalDate date, String securityId, String column) {
        List<BigDecimal> rows = jdbc.queryForList("SELECT " + column + " FROM FC_position_daily_position_tbl WHERE security_id=? AND business_date=?",
                BigDecimal.class, securityId, date);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void assertDailyEqualsMasterTotals(LocalDate date) {
        for (String sec : List.of(A, B, C)) {
            BigDecimal total = jdbc.queryForObject("SELECT COALESCE(SUM(current_units),0) FROM FC_position_master_tbl WHERE security_id=?", BigDecimal.class, sec);
            assertThat(daily(date, sec, "closing_units")).as("closing " + sec).isEqualByComparingTo(total);
        }
    }

    @Test
    void dailyPositions_seedScenario_openingBuySellClosing_rejectedOrderIgnored_andMatchesPositionMaster() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);                                    // R1-R5 confirmed, R6 (exchange) rejected

        PhaseResult result = positionService.generateDailyPositions(DATE);

        assertThat(result.counts()).containsEntry("generated", SECURITIES);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", DATE)).isEqualTo(SECURITIES);
        // A: opening 650 + purchase 1000 (R1) - redemptions 120 (R3) and 30 (R5) = 1500
        assertThat(daily(DATE, A, "opening_units")).isEqualByComparingTo("650");
        assertThat(daily(DATE, A, "buy_units")).isEqualByComparingTo("1000");
        assertThat(daily(DATE, A, "sell_units")).isEqualByComparingTo("150");
        assertThat(daily(DATE, A, "closing_units")).isEqualByComparingTo("1500");
        // B: the rejected exchange contributes nothing; only the 75.5-share redemption counts
        assertThat(daily(DATE, B, "opening_units")).isEqualByComparingTo("200");
        assertThat(daily(DATE, B, "buy_units")).isEqualByComparingTo("0");
        assertThat(daily(DATE, B, "sell_units")).isEqualByComparingTo("75.5");
        assertThat(daily(DATE, B, "closing_units")).isEqualByComparingTo("124.5");
        // C: new position created by R2
        assertThat(daily(DATE, C, "opening_units")).isEqualByComparingTo("0");
        assertThat(daily(DATE, C, "buy_units")).isEqualByComparingTo("200");
        assertThat(daily(DATE, C, "closing_units")).isEqualByComparingTo("200");
        assertDailyEqualsMasterTotals(DATE);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE closing_units <> opening_units + buy_units - sell_units")).isZero();
    }

    @Test
    void dailyPositions_rerun_isIdempotent_andCreatesNoDuplicates() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        positionService.generateDailyPositions(DATE);
        List<String> first = jdbc.queryForList("SELECT security_id||'|'||opening_units||'|'||buy_units||'|'||sell_units||'|'||closing_units "
                + "FROM FC_position_daily_position_tbl WHERE business_date=? ORDER BY 1", String.class, DATE);

        positionService.generateDailyPositions(DATE);
        execution.executeTradeDate(DATE);                                    // a duplicate execution changes nothing either
        positionService.generateDailyPositions(DATE);

        assertThat(jdbc.queryForList("SELECT security_id||'|'||opening_units||'|'||buy_units||'|'||sell_units||'|'||closing_units "
                + "FROM FC_position_daily_position_tbl WHERE business_date=? ORDER BY 1", String.class, DATE)).isEqualTo(first);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", DATE)).isEqualTo(SECURITIES);
        assertThat(count("SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl")).isEqualTo(5);
    }

    @Test
    void dailyPositions_exchange_countsSourceAsSell_andDestinationAsBuy() {
        clearSeedOrders();
        initialNav(DATE);
        order(EX, "E01", "ACC0122", A, B, "60", 1);                          // 60 x 10 = 600 -> 600 / 20 = 30 units of B
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        positionService.generateDailyPositions(DATE);

        assertThat(daily(DATE, A, "sell_units")).isEqualByComparingTo("60");
        assertThat(daily(DATE, A, "buy_units")).isEqualByComparingTo("0");
        assertThat(daily(DATE, A, "closing_units")).isEqualByComparingTo("590");
        assertThat(daily(DATE, B, "buy_units")).isEqualByComparingTo("30");
        assertThat(daily(DATE, B, "sell_units")).isEqualByComparingTo("0");
        assertThat(daily(DATE, B, "closing_units")).isEqualByComparingTo("230");
        assertDailyEqualsMasterTotals(DATE);
    }

    @Test
    void dailyPositions_multipleOrdersOnTheSameSecurity_areSummed() {
        clearSeedOrders();
        initialNav(DATE);
        order(R1, "P01", "ACC0122", A, "10000", null, 1);                    // +1000
        order(R2, "P01", "ACC0576", A, "5000", null, 2);                     // +500
        order(R3, "R01", "ACC0122", A, "1000", null, 3);                     // -100
        order(R4, "R02", "ACC0576", A, "20", null, 4);                       // -20
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        positionService.generateDailyPositions(DATE);

        assertThat(daily(DATE, A, "buy_units")).isEqualByComparingTo("1500");
        assertThat(daily(DATE, A, "sell_units")).isEqualByComparingTo("120");
        assertThat(daily(DATE, A, "closing_units")).isEqualByComparingTo("2030");
        assertDailyEqualsMasterTotals(DATE);
    }

    @Test
    void dailyPositions_nextDayOpensWithThePreviousClosing() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        positionService.generateDailyPositions(DATE);

        LocalDate friday = LocalDate.of(2026, 12, 18);
        positionService.generateDailyPositions(friday);                // no orders that day

        assertThat(daily(friday, A, "opening_units")).isEqualByComparingTo("1500");
        assertThat(daily(friday, A, "closing_units")).isEqualByComparingTo("1500");
        assertThat(daily(friday, A, "buy_units")).isEqualByComparingTo("0");
        assertThat(daily(friday, B, "closing_units")).isEqualByComparingTo("124.5");
    }

    @Test
    void dailyPositions_areBlocked_untilEveryOrderIsTerminal_andWriteNothing() {
        receipt.processTradeDate(DATE);                                      // six orders WAITING_FOR_NAV, no NAV yet

        assertThatThrownBy(() -> positionService.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class)
                .hasMessageContaining("not yet CONFIRMED/REJECTED");
        assertThatThrownBy(() -> positionService.generateDailyPositions(LocalDate.of(2026, 12, 18))).isInstanceOf(PhaseBlockedException.class);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date >= ?", DATE)).isZero();
    }

    @Test
    void dailyPositions_withoutABaseline_areBlockedWhileHoldingsExist() {
        jdbc.update("DELETE FROM FC_position_daily_position_tbl");
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        assertThatThrownBy(() -> positionService.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class)
                .hasMessageContaining("baseline");
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl")).isZero();
    }

    @Test
    void exchangeRollback_leavesNoPositionChange_blocksDaily_andRecoversOnRetry() {
        clearSeedOrders();
        initialNav(DATE);
        order(EX, "E01", "ACC0122", A, B, "60", 1);
        receipt.processTradeDate(DATE);
        org.mockito.Mockito.doCallRealMethod().doThrow(new IllegalStateException("destination leg failed")).doCallRealMethod()
                .when(positionRepository).applyDelta(any(), any(), any());

        PhaseResult failed = execution.executeTradeDate(DATE);               // source debit applied, destination credit fails -> whole order rolls back

        assertThat(failed.counts()).containsEntry("failed", 1).containsEntry("confirmed", 0);
        assertThat(units("ACC0122", A)).isEqualByComparingTo("500");
        assertThat(units("ACC0122", B)).isEqualByComparingTo("200");
        assertThat(status(EX)).isEqualTo("WAITING_FOR_NAV");
        assertThatThrownBy(() -> positionService.generateDailyPositions(DATE)).isInstanceOf(PhaseBlockedException.class);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", DATE)).isZero();

        org.mockito.Mockito.reset(positionRepository);
        assertThat(execution.executeTradeDate(DATE).counts()).containsEntry("confirmed", 1);
        positionService.generateDailyPositions(DATE);
        assertThat(daily(DATE, A, "closing_units")).isEqualByComparingTo("590");
        assertThat(daily(DATE, B, "closing_units")).isEqualByComparingTo("230");
        assertDailyEqualsMasterTotals(DATE);
    }

    @Test
    void dailyQueryEndpoint_filtersAndPages_andThereIsNoManualTrigger() throws Exception {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        positionService.generateDailyPositions(DATE);
        mvc.perform(post("/api/phases/daily").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isNotFound());
        mvc.perform(get("/api/query/positions/daily").param("date", "2026-12-17").param("securityId", A))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].securityId").value(A)).andExpect(jsonPath("$.items[0].businessDate").value("2026-12-17"))
                .andExpect(jsonPath("$.items[0].openingUnits").value(650.0)).andExpect(jsonPath("$.items[0].buyUnits").value(1000.0))
                .andExpect(jsonPath("$.items[0].sellUnits").value(150.0)).andExpect(jsonPath("$.items[0].closingUnits").value(1500.0));
        mvc.perform(get("/api/query/positions/daily").param("date", "2026-12-17")).andExpect(jsonPath("$.totalElements").value(SECURITIES));
        mvc.perform(get("/api/query/positions/daily").param("size", "3").param("page", "1")).andExpect(jsonPath("$.items.length()").value(3));
        mvc.perform(get("/api/query/positions/daily").param("date", "2026-12-25")).andExpect(jsonPath("$.totalElements").value(0));
    }
    private String dailyRawState() {
        return String.join(";", jdbc.queryForList("SELECT security_id||'|'||business_date||'|'||opening_units||'|'||buy_units||'|'||sell_units||'|'||closing_units||'|'||generated_at "
                + "FROM FC_position_daily_position_tbl ORDER BY 1", String.class));
    }

    // ------------------------------------------------------------------ trading calendar at receipt and automatic daily positions

    private static final LocalDate THU = LocalDate.of(2026, 12, 17);
    private static final LocalDate FRI = LocalDate.of(2026, 12, 18);
    private static final LocalDate MON = LocalDate.of(2026, 12, 21);

    /** Re-dates an order already inserted by order(...): the requested trade date and the receipt time (local time in the calendar zone, IST). */
    private void requested(String ref, LocalDate tradeDate, String receivedLocal) {
        jdbc.update("UPDATE FC_inbound_orders_master_tbl SET trade_date = ?, received_at = ? WHERE reference_id = ?",
                tradeDate, Timestamp.valueOf(receivedLocal), ref);
    }

    private LocalDate tradeDateOf(String ref) {
        return jdbc.queryForObject("SELECT trade_date FROM FC_inbound_orders_master_tbl WHERE reference_id = ?", LocalDate.class, ref);
    }

    private com.dtcc.intern.demo.service.DailyPositionAutomationService automationAt(String utcInstant) {
        java.time.Clock clock = Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC);
        PositionService service = new PositionService(orderRepository, confirmedRepository, positionRepository, masterRepository, txTemplate, calendar, clock);
        return new com.dtcc.intern.demo.service.DailyPositionAutomationService(service, positionRepository, calendar, clock);
    }

    @Test
    void tradeDateAssignment_appliesToPurchaseRedemptionAndExchange_acrossTheCutoffWeekendsAndHolidays() {
        clearSeedOrders();
        // [reference, type, requested date, received IST, expected trade date]
        Object[][] cases = {
                {"20261221000000401", "P01", THU, "2026-12-17 15:59:59", THU},                 // Thursday before 4 PM: same day
                {"20261221000000402", "R01", THU, "2026-12-17 16:00:00", FRI},                 // at/after 4 PM: next trading day
                {"20261221000000403", "E01", THU, "2026-12-17 23:30:00", FRI},
                {"20261221000000404", "P01", FRI, "2026-12-18 17:00:00", MON},                 // Friday after 4 PM: Saturday and Sunday skipped
                {"20261221000000405", "R01", LocalDate.of(2026, 12, 19), "2026-12-19 11:00:00", MON},    // Saturday
                {"20261221000000406", "E01", LocalDate.of(2026, 12, 20), "2026-12-20 11:00:00", MON},    // Sunday
                {"20261221000000407", "P01", LocalDate.of(2026, 12, 24), "2026-12-24 10:00:00", LocalDate.of(2026, 12, 24)},   // day before the holiday
                {"20261221000000408", "R01", LocalDate.of(2026, 12, 25), "2026-12-25 11:00:00", LocalDate.of(2026, 12, 28)},   // Christmas (holiday) -> next Monday
                {"20261221000000409", "E01", LocalDate.of(2026, 12, 24), "2026-12-24 17:00:00", LocalDate.of(2026, 12, 28)},   // after 4 PM, Friday is a holiday
                {"20261221000000410", "P01", LocalDate.of(2026, 12, 22), "2026-12-21 10:00:00", LocalDate.of(2026, 12, 22)},   // a later valid date is kept
                {"20261221000000411", "P01", LocalDate.of(2026, 12, 23), "2026-12-23 09:00:00", LocalDate.of(2026, 12, 23)},
        };
        for (Object[] c : cases) {
            String type = (String) c[1];
            switch (type) {
                case "E01" -> order((String) c[0], type, "ACC0122", A, B, "10", 1);
                case "R01" -> order((String) c[0], type, "ACC0122", A, "100", null, 1);
                default -> order((String) c[0], type, "ACC0122", A, "10000", null, 1);
            }
            requested((String) c[0], (LocalDate) c[2], (String) c[3]);
        }

        for (LocalDate d : List.of(THU, FRI, LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25),
                LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 28))) {
            receipt.processTradeDate(d);
        }

        for (Object[] c : cases) {
            assertThat(tradeDateOf((String) c[0])).as((String) c[0] + " " + c[1] + " received " + c[3]).isEqualTo(c[4]);
            assertThat(calendar.isTradingDay(tradeDateOf((String) c[0]))).as("never a weekend or holiday").isTrue();
        }
        assertThat(count("SELECT COUNT(*) FROM FC_order_status_history_tbl WHERE reference_id = ? AND remarks LIKE 'Trade date moved%'", "20261221000000402")).isEqualTo(1);
    }

    @Test
    void movedOrder_staysReceived_thenIsValidatedOnItsNewDate() {
        clearSeedOrders();
        order(R1, "P01", "ACC0122", A, "10000", null, 1);
        requested(R1, THU, "2026-12-17 17:30:00");

        PhaseResult first = receipt.processTradeDate(THU);

        assertThat(first.counts()).containsEntry("reassigned", 1).containsEntry("validated", 0);
        assertThat(status(R1)).isEqualTo("RECEIVED");
        assertThat(tradeDateOf(R1)).isEqualTo(FRI);
        assertThat(count("SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE message_type = 'ACK'")).isZero();

        assertThat(receipt.processTradeDate(FRI).counts()).containsEntry("validated", 1);
        assertThat(status(R1)).isEqualTo("WAITING_FOR_NAV");
        assertThat(receipt.processTradeDate(THU).counts()).containsEntry("reassigned", 0);             // nothing left on the old date
    }

    @Test
    void closedTradingDay_takesNoMoreOrders() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        automationAt("2026-12-17T10:30:00Z").generateDue();                                          // 16:00 IST: the 17th is closed and generated
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", THU)).isEqualTo(SECURITIES);

        order(R1 + "9", "P01", "ACC0122", A, "1000", null, 1);                                        // a late order that still asks for the 17th
        requested(R1 + "9", THU, "2026-12-17 09:00:00");
        receipt.processTradeDate(THU);

        assertThat(tradeDateOf(R1 + "9")).as("the 17th already has its daily position").isEqualTo(FRI);
    }

    @Test
    void automaticDaily_generatesAfterTheCutoff_onceAllOrdersAreTerminal_andIsIdempotent() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        assertThat(automationAt("2026-12-17T10:29:00Z").generateDue()).as("15:59 IST: day still open").isEmpty();
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", THU)).isZero();

        List<PhaseResult> results = automationAt("2026-12-17T10:30:00Z").generateDue();               // 16:00 IST
        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo(PhaseResult.COMPLETED);
        assertThat(daily(THU, A, "opening_units")).isEqualByComparingTo("650");
        assertThat(daily(THU, A, "closing_units")).isEqualByComparingTo("1500");
        assertDailyEqualsMasterTotals(THU);

        String state = dailyRawState();
        assertThat(automationAt("2026-12-17T11:00:00Z").generateDue()).as("a retry finds nothing left to do").isEmpty();
        assertThat(automationAt("2026-12-17T11:05:00Z").generateDue()).isEmpty();                   // a "restarted" instance
        assertThat(dailyRawState()).as("no duplicates, no rewrite").isEqualTo(state);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", THU)).isEqualTo(SECURITIES);
    }

    @Test
    void automaticDaily_waitsWhileOrdersAreStillProcessing_thenGeneratesOnce() {
        receipt.processTradeDate(DATE);                                                              // six orders WAITING_FOR_NAV: no NAV, not terminal

        List<PhaseResult> waiting = automationAt("2026-12-17T10:31:00Z").generateDue();
        assertThat(waiting).hasSize(1);
        assertThat(waiting.get(0).status()).isEqualTo(PhaseResult.BLOCKED);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", THU)).isZero();
        assertThat(automationAt("2026-12-17T10:36:00Z").generateDue().get(0).status()).as("still retrying").isEqualTo(PhaseResult.BLOCKED);

        initialNav(DATE);
        execution.executeTradeDate(DATE);
        assertThat(automationAt("2026-12-17T10:41:00Z").generateDue().get(0).status()).isEqualTo(PhaseResult.COMPLETED);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = ?", THU)).isEqualTo(SECURITIES);
        assertDailyEqualsMasterTotals(THU);
    }

    @Test
    void automaticDaily_rejectedOrdersAreExcluded_andNextDayOrdersStayOutOfTheClosedDay() {
        initialNav(DATE);
        order(R1 + "8", "P01", "ACC0122", A, "1000", null, 1);                                        // received after the 4 PM cutoff
        requested(R1 + "8", THU, "2026-12-17 18:00:00");
        receipt.processTradeDate(THU);                                                               // six seed orders validated; the late one moves to the 18th
        execution.executeTradeDate(THU);                                                             // R6 (exchange) is rejected

        automationAt("2026-12-17T20:00:00Z").generateDue();

        assertThat(status(R6)).isEqualTo("REJECTED");
        assertThat(daily(THU, B, "buy_units")).as("rejected exchange adds nothing").isEqualByComparingTo("0");
        assertThat(daily(THU, A, "buy_units")).as("the after-cutoff purchase is not in the 17th").isEqualByComparingTo("1000");
        assertThat(status(R1 + "8")).isEqualTo("RECEIVED");
        assertThat(tradeDateOf(R1 + "8")).isEqualTo(FRI);
        assertThat(daily(THU, A, "closing_units")).isEqualByComparingTo("1500");
        assertDailyEqualsMasterTotals(THU);

        // the 18th picks the late order up: opening = the 17th's closing
        receipt.processTradeDate(FRI);
        execution.executeTradeDate(FRI);
        setNav(FRI, A, new BigDecimal("10"));
        execution.executeTradeDate(FRI);
        automationAt("2026-12-18T11:00:00Z").generateDue();
        assertThat(daily(FRI, A, "opening_units")).isEqualByComparingTo(daily(THU, A, "closing_units"));
        assertThat(daily(FRI, A, "buy_units")).isEqualByComparingTo("100");                           // 1000 / NAV 10
        assertDailyEqualsMasterTotals(FRI);
    }

    @Test
    void automaticDaily_skipsWeekendsAndHolidays_andCatchesUpAfterMissedRuns() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        BigDecimal thursdayClosing = new BigDecimal("1500");

        // the application was down from Thursday evening until Monday 28 December 17:00 IST; Friday 25th is a holiday
        List<PhaseResult> results = automationAt("2026-12-28T11:30:00Z").generateDue();

        List<LocalDate> generated = jdbc.queryForList("SELECT DISTINCT business_date FROM FC_position_daily_position_tbl WHERE business_date > ? ORDER BY 1",
                LocalDate.class, PREVIOUS);
        assertThat(generated).containsExactly(THU, FRI, MON, LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 24),
                LocalDate.of(2026, 12, 28));                                                       // no 19, 20 (weekend), 25 (holiday), 26, 27 (weekend)
        assertThat(results).hasSize(7).allSatisfy(r -> assertThat(r.status()).isEqualTo(PhaseResult.COMPLETED));
        assertThat(daily(LocalDate.of(2026, 12, 28), A, "opening_units")).as("Monday opens with Thursday 24th's closing, the holiday skipped")
                .isEqualByComparingTo(daily(LocalDate.of(2026, 12, 24), A, "closing_units")).isEqualByComparingTo(thursdayClosing);
        assertThat(daily(MON, A, "opening_units")).as("Monday 21st opens with Friday's closing").isEqualByComparingTo(daily(FRI, A, "closing_units"));
        assertDailyEqualsMasterTotals(LocalDate.of(2026, 12, 28));
        assertThat(automationAt("2026-12-28T11:35:00Z").generateDue()).isEmpty();

        // and nothing happens on a non-trading day
        assertThat(automationAt("2026-12-29T06:00:00Z").generateDue()).as("Tuesday before the cutoff: the 28th is already done").isEmpty();
    }

    @Test
    void automaticDaily_onAHoliday_andOnAWeekend_generatesNothingNew() {
        initialNav(DATE);
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);
        automationAt("2026-12-24T11:30:00Z").generateDue();                                          // Thursday 24th 17:00 IST: everything up to the 24th

        assertThat(automationAt("2026-12-25T12:00:00Z").generateDue()).as("Christmas").isEmpty();
        assertThat(automationAt("2026-12-26T12:00:00Z").generateDue()).as("Saturday").isEmpty();
        assertThat(automationAt("2026-12-27T12:00:00Z").generateDue()).as("Sunday").isEmpty();
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date IN (?,?,?)",
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 27))).isZero();
    }

    @Test
    void automaticDaily_exchangeAndRedemption_flowIntoDailyAndStayConsistentWithPositions() {
        clearSeedOrders();
        initialNav(DATE);
        order(R1, "P01", "ACC0122", A, "10000", null, 1);                                             // +1000 A
        order(R2, "R01", "ACC0122", A, "500", null, 2);                                               // -50 A
        order(EX, "E01", "ACC0122", A, B, "60", 3);                                                   // -60 A, +30 B
        receipt.processTradeDate(DATE);
        execution.executeTradeDate(DATE);

        automationAt("2026-12-17T10:30:00Z").generateDue();

        assertThat(daily(THU, A, "buy_units")).isEqualByComparingTo("1000");
        assertThat(daily(THU, A, "sell_units")).isEqualByComparingTo("110");
        assertThat(daily(THU, B, "buy_units")).isEqualByComparingTo("30");
        assertDailyEqualsMasterTotals(THU);
        assertThat(count("SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE closing_units <> opening_units + buy_units - sell_units")).isZero();
    }

}
