package com.dtcc.intern.demo;

import com.dtcc.intern.demo.dto.PhaseResult;
import com.dtcc.intern.demo.exception.PhaseBlockedException;
import com.dtcc.intern.demo.scheduler.NavScheduler;
import com.dtcc.intern.demo.service.NavService;
import com.dtcc.intern.demo.service.ReceiptProcessingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * MILESTONES 1-3 - receipt stage, NAV simulation and the NAV scheduler (no pricing, execution, positions, reconciliation). Real-PostgreSQL workflow tests against a DISPOSABLE test database that already contains the 20 fc_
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
    private static final String A = "US0000000010";      // HDFC Large Cap Equity, FF001, minimum 1000, bootstrap NAV 10
    private static final String B = "US0000000028";      // HDFC Mid Cap Equity,   FF001, minimum 500,  bootstrap NAV 20
    private static final String C = "US0000000036";      // ICICI Core Bond,       FF002, minimum 2500, bootstrap NAV 25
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

    private BigDecimal units(String acc, String sec) {
        return jdbc.queryForObject("SELECT current_units FROM FC_position_master_tbl WHERE dist_acc_id=? AND security_id=?", BigDecimal.class, acc, sec);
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
        mvc.perform(post("/api/phases/execute").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isNotFound());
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

    // ------------------------------------------------------------------ NAV simulation, retrieval, duplicate prevention

    @Test
    void navEndpoint_withoutHistoryGeneratesNothing_bootstrapIsExplicit_andARerunNeverOverwrites() throws Exception {
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.counts.generated").value(0)).andExpect(jsonPath("$.counts.skippedMissingPreviousNav").value(SECURITIES));
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).as("nothing is bootstrapped automatically").isZero();
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17")).andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17").param("bootstrap", "true").param("fluctuation", "0").param("seed", "1"))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$.counts.generated").value(SECURITIES))
                .andExpect(jsonPath("$.messages[1]").value("Bootstrap: 8 created, 0 already existing"));
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl WHERE nav_date = ?", PREVIOUS)).isEqualTo(SECURITIES);
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17")).andExpect(jsonPath("$.length()").value(SECURITIES))
                .andExpect(jsonPath("$[0].securityId").value(A)).andExpect(jsonPath("$[0].navValue").value(10.0));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17").param("securityId", B)).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].securityId").value(B)).andExpect(jsonPath("$[0].navValue").value(20.0));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-16").param("securityId", C)).andExpect(jsonPath("$[0].navValue").value(25.0));

        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17").param("fluctuation", "0.5").param("seed", "2"))
                .andExpect(jsonPath("$.counts.generated").value(0)).andExpect(jsonPath("$.counts.alreadyExisting").value(SECURITIES));
        mvc.perform(get("/api/query/nav").param("date", "2026-12-17").param("securityId", B)).andExpect(jsonPath("$[0].navValue").value(20.0));

        mvc.perform(get("/api/query/nav")).andExpect(MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-19")).andExpect(MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(post("/api/phases/nav").param("date", "2026-12-17").param("fluctuation", "1")).andExpect(MockMvcResultMatchers.status().isBadRequest());
    }

    @Test
    void navFluctuation_staysWithinTheConfiguredRange_andUsesThePreviousTradingDay() {
        navService.bootstrapPreviousDay(DATE);
        navService.generateNav(DATE, null, 7L);       // default fluctuation 0.10

        List<BigDecimal> previous = jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, PREVIOUS);
        List<BigDecimal> today = jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, DATE);
        assertThat(today).hasSize(SECURITIES);
        for (int i = 0; i < SECURITIES; i++) {
            assertThat(today.get(i)).isBetween(previous.get(i).multiply(new BigDecimal("0.90")), previous.get(i).multiply(new BigDecimal("1.10")));
        }
        // Monday 2026-12-21: its previous trading day is Friday 2026-12-18, which has no NAV, so every security is skipped.
        PhaseResult monday = navService.generateNav(LocalDate.of(2026, 12, 21), null, 7L);
        assertThat(monday.counts()).containsEntry("generated", 0).containsEntry("skippedMissingPreviousNav", SECURITIES);
    }

    // ------------------------------------------------------------------ 4 PM scheduler against the real database

    private NavScheduler schedulerAt(String utcInstant) {
        return new NavScheduler(navService, Clock.fixed(Instant.parse(utcInstant), ZoneOffset.UTC), "America/New_York");
    }

    @Test
    void scheduler_generatesNavOnce_neverOverwrites_andNeverBootstrapsMissingHistory() {
        schedulerAt("2026-12-17T21:00:00Z").run();      // 16:00 New York, but there is no previous-day NAV yet
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).as("no automatic bootstrap").isZero();

        navService.bootstrapPreviousDay(DATE);           // explicit, manual bootstrap
        schedulerAt("2026-12-17T21:00:00Z").run();
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl WHERE nav_date = ?", DATE)).isEqualTo(SECURITIES);
        List<BigDecimal> first = jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, DATE);

        schedulerAt("2026-12-17T21:00:05Z").run();      // restart / rerun: idempotent
        assertThat(jdbc.queryForList("SELECT nav_value FROM FC_nav_tbl WHERE nav_date = ? ORDER BY security_id", BigDecimal.class, DATE))
                .containsExactlyElementsOf(first);
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl")).isEqualTo(2 * SECURITIES);
        assertThat(count("SELECT COUNT(*) FROM FC_inbound_orders_master_tbl WHERE status <> 'RECEIVED'")).as("the scheduler only generates NAV").isZero();
    }

    @Test
    void scheduler_onAWeekend_failsSafely_andCreatesNothing() {
        navService.bootstrapPreviousDay(DATE);
        schedulerAt("2026-12-19T21:00:00Z").run();       // Saturday: logged, not thrown
        assertThat(count("SELECT COUNT(*) FROM FC_nav_tbl WHERE nav_date = ?", LocalDate.of(2026, 12, 19))).isZero();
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
}
