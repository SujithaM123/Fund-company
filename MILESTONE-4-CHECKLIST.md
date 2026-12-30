# Milestone 4 checklist - pricing, final validation and atomic execution

Branch `milestone-1`. Builds on commit `ab4feb1` (NAV scheduler + simplified query API). If your office project is still
at `1161588` (Milestone 2), apply `MILESTONE-3-API-CHECKLIST.md` first, then this file.
Copy **whole files** from the repository paths below; no line-by-line edits are needed.

Not implemented (still one-line stubs): daily positions (`PositionService`, `EndOfDayService`, daily-position
entity/repository/DTO), reconciliation, ActiveMQ, webhooks. Database schema, seed data and the Drools rules are unchanged.

## 1. Newly implemented files (were `package`-only stubs)

| File | Content |
|---|---|
| `src/main/java/com/dtcc/intern/demo/service/PricingService.java` | BigDecimal pricing for P01, R01, R02, R03, E01 |
| `src/main/java/com/dtcc/intern/demo/service/ExecutionService.java` | final validation + atomic execution, one transaction per order |
| `src/main/java/com/dtcc/intern/demo/dto/PricingResult.java` | pricing output |
| `src/main/java/com/dtcc/intern/demo/dto/ConfirmationPayload.java` | confirmation outbox payload |
| `src/main/java/com/dtcc/intern/demo/dto/ConfirmationResponse.java` | confirmed-order read model (used by `ConfirmedOrderRepository.findConfirmation`; no endpoint yet) |
| `src/main/java/com/dtcc/intern/demo/entity/PositionMaster.java` | `fc_position_master_tbl` |
| `src/main/java/com/dtcc/intern/demo/entity/ConfirmedOrderExchangeChild.java` | `fc_confirmed_orders_exchange_child_tbl` |
| `src/main/java/com/dtcc/intern/demo/repository/PositionRepository.java` | position lock (`FOR UPDATE`), debit, credit-or-create (`ON CONFLICT`) |
| `src/main/java/com/dtcc/intern/demo/repository/ConfirmedOrderRepository.java` | confirmed-order inserts (plain INSERT, duplicates fail loudly) |
| `src/test/java/com/dtcc/intern/demo/service/PricingServiceTest.java` | 12 pricing/rounding unit tests |
| `src/test/java/com/dtcc/intern/demo/service/ExecutionServiceTest.java` | 23 orchestration tests (Drools + mocked repositories + recording transaction manager) |

## 2. Modified existing files (replace with the repository version)

| File | Change |
|---|---|
| `service/OutboxService.java` | adds `recordConfirmation` (event id `CNF-<referenceId>`) |
| `service/NavService.java` | removes `bootstrapPreviousDay` and the bootstrap constructor parameter; constructor is now `(NavRepository, MasterDataRepository, fluctuation)` |
| `controller/PhaseController.java` | `POST /api/phases/nav` removed, `POST /api/phases/execute` added; constructor `(ReceiptProcessingService, ExecutionService)` |
| `config/AppConfig.java` | `@EnableConfigurationProperties` removed (only the `Clock` bean remains) |
| `config/OpenApiConfig.java` | description text |
| `scheduler/NavScheduler.java` | javadoc wording only |
| `src/main/resources/application.yml` | `fc.nav.bootstrap.*` removed; comment on `fc.manual-endpoints.enabled` |
| `README.md` | scope, pricing table, endpoints, Swagger steps |
| tests: `ApplicationWiringTest`, `ControllerTest`, `NavServiceTest`, `NavSchedulerTest`, `SchemaMetadataTest` (13 entities), `PostgresWorkflowTest` (42 tests) | adapted to the above + new execution tests |

All paths are under `src/main/java/com/dtcc/intern/demo/` (or `src/test/java/...`) unless they start with `src/` or are at the root.

## 3. Removed files

| File | Why |
|---|---|
| `src/main/java/com/dtcc/intern/demo/config/NavBootstrapProperties.java` | NAV bootstrap and bootstrap price configuration removed; initial NAV is loaded with SQL |

**Unchanged:** `QueryController`, `QueryService`, `GlobalExceptionHandler`, `NavScheduler` logic, `SchedulerConfig`, all receipt classes, `RuleEngineService`, the four `.drl` files, `InboundOrderRepository`, `pom.xml`, all `db/*.sql` scripts, `NavRepository`.

## 4. Configuration changes

Delete from `application.yml` the whole block:

```yaml
    bootstrap:
      default-price: 10
      prices: {...}
```

Kept: `fc.nav.fluctuation` (0.10), `fc.scheduler.enabled/cron/zone` (cron `0 0 16 * * MON-FRI`, zone `America/New_York`),
`fc.manual-endpoints.enabled`. No new properties, no environment variable changes.

## 5. Behaviour summary

* Order lifecycle: `WAITING_FOR_NAV` -> `PRICED` -> `CONFIRMED`, or `WAITING_FOR_NAV` -> `REJECTED`.
* Execution is per order in one transaction: lock order row, lock position rows (account, security ascending), price
  (Java), validate priced values against **locked actual holdings** (Drools `FINAL` stage), then history + confirmed order
  (+ exchange child) + position changes + outbox. Both exchange legs are in that same transaction.
* Missing NAV (source, or exchange destination) -> nothing is written, order stays `WAITING_FOR_NAV`.
* Business failure -> `REJECTED` + history (rule code in `remarks`) + `REJECTION` outbox; no holding changes.
* Technical failure -> full rollback, order stays `WAITING_FOR_NAV`, others continue, response `status: PARTIAL`, `failed > 0`.
* Duplicate execution: a non-`WAITING_FOR_NAV` order is skipped; the confirmed-order primary key and the outbox id (`CNF-...`) are a second guard.
* Orders run in `received_at, reference_id` order; the trade date is blocked (409) while an earlier date has unresolved orders.
* Pricing (units scale 8, amount 4): P01 units DOWN; R01 units HALF_UP; R02/R03 amount HALF_UP; E01 proceeds HALF_UP, destination units DOWN.

## 6. Swagger testing steps

Prepare a **disposable** database: schema `01`, seed `02`, then the NAV rows (initial NAV is SQL-managed). Start with
`FC_DB_URL` etc. pointing at that database. Swagger: `http://localhost:8080/swagger-ui/index.html`.

```sql
INSERT INTO FC_nav_tbl (security_id, nav_date, nav_value) VALUES
('US0000000010','2026-12-17',10), ('US0000000028','2026-12-17',20), ('US0000000036','2026-12-17',25),
('US0000000044','2026-12-17',10), ('US0000000051','2026-12-17',10), ('US0000000069','2026-12-17',10),
('US0000000077','2026-12-17',10), ('US0000000085','2026-12-17',10);
```

| # | Request | Expected |
|---|---|---|
| 1 | `POST /api/phases/execute?date=2026-12-17` (before receipt) | 200, `confirmed 0`, `rejected 0` (orders are still `RECEIVED`, not eligible) |
| 2 | `POST /api/phases/receipt?date=2026-12-17` | 200, `validated 6`, `rejected 0` |
| 3 | `POST /api/phases/execute?date=2026-12-17` | 200, `status COMPLETED`, `confirmed 5`, `rejected 1`, `stillWaitingForNav 0` |
| 4 | `POST /api/phases/execute?date=2026-12-17` again | 200, all counts 0 (duplicate execution changes nothing) |
| 5 | `GET /api/query/orders?date=2026-12-17&status=CONFIRMED` | 5 orders (`...001` to `...005`) |
| 6 | `GET /api/query/orders?date=2026-12-17&status=REJECTED` | `20261221000000006` (E01 `ACC0576`, `US0000000010` -> `US0000000028`, 30 shares) |
| 7 | `GET /api/query/orders/20261221000000001/history` | `RECEIVED, VALIDATED, WAITING_FOR_NAV, PRICED, CONFIRMED` |
| 8 | `GET /api/query/orders/20261221000000006/history` | ends with `REJECTED`, remarks start `FC_SHARES_ACTUAL: ...` |
| 9 | `GET /api/query/outbox?messageType=CONFIRMATION` | 5 rows, `PENDING`; `messageType=REJECTION` -> 1 row; `ACK` -> 6 |
| 10 | `GET /api/query/nav?date=2026-12-17` | 8 rows (A 10, B 20, C 25, five at 10) |
| 11 | `POST /api/phases/nav?date=2026-12-17` | 404 (endpoint removed) |
| 12 | `POST /api/phases/execute` (no date) | 400 |

Why `...006` is rejected: orders run in `received_at` order, so `...005` (full liquidation of `ACC0576`/`US0000000010`)
empties the holding before the exchange `...006` is checked.

Other scenarios (all covered by the automated tests, optional by hand): missing NAV -> delete the NAV row of the date,
execute -> `stillWaitingForNav`, order stays `WAITING_FOR_NAV`; insert the NAV and execute again -> confirmed. Earlier trade
date with an unresolved order -> 409. Successful exchange: shares 60 on `ACC0122`, `US0000000010` -> `US0000000028`
(NAV 10 / 20) -> 600.0000 proceeds, 30 destination units. Rejected exchange: 30 shares -> proceeds 300 < destination
minimum 500 -> `FC_EX_MIN_ACTUAL`.

## 7. SQL verification queries (after steps 1-4)

```sql
SELECT reference_id, status FROM FC_inbound_orders_master_tbl ORDER BY reference_id;
-- 001..005 CONFIRMED, 006 REJECTED

SELECT reference_id, order_type_code, nav, units, amount FROM FC_confirmed_orders_master_tbl ORDER BY reference_id;
-- 001 P01 10 1000 10000 | 002 P01 25 200 5000 | 003 R01 10 120 1200 | 004 R02 20 75.5 1510 | 005 R03 10 30 300

SELECT dist_acc_id, security_id, current_units FROM FC_position_master_tbl ORDER BY dist_acc_id, security_id;
-- ACC0122 US0000000010 1500 | ACC0122 US0000000028 124.5 | ACC0233 US0000000036 200 | ACC0576 US0000000010 0

SELECT COUNT(*) FROM FC_position_master_tbl WHERE current_units < 0;                 -- 0
SELECT COUNT(*) FROM FC_confirmed_orders_exchange_child_tbl;                           -- 0 (no exchange was confirmed)
SELECT reference_id, status, remarks FROM FC_order_status_history_tbl WHERE reference_id IN ('20261221000000001','20261221000000006') ORDER BY reference_id, status_at;
SELECT message_type, COUNT(*) FROM FC_message_outbox_tbl GROUP BY message_type;        -- ACK 6, CONFIRMATION 5, REJECTION 1
SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE delivery_status <> 'PENDING';        -- 0
SELECT COUNT(*) FROM FC_position_daily_position_tbl WHERE business_date = DATE '2026-12-17';   -- 0 (daily positions are a later milestone)
```

Seed holdings before execution: `ACC0122`/A 500, `ACC0122`/B 200, `ACC0576`/A 150.

## 8. Test results (disposable PostgreSQL 18.7, local test database `fc_test` on the personal machine; the office database was never accessed)

| Run | Result |
|---|---|
| `mvn clean test` with the disposable database | **183 tests, 0 failures, 0 errors, 0 skipped** - BUILD SUCCESS |
| `mvn clean test` without database variables | 183 tests, 0 failures, 45 skipped (42 `PostgresWorkflowTest` + 3 `SchemaMetadataTest`) - BUILD SUCCESS |
| Live run of the packaged jar against the disposable database | receipt 6 validated; execute `confirmed 5, rejected 1`; second execute all 0; `POST /api/phases/nav` -> 404 |

Per class (with database): ApplicationWiringTest 2, ControllerTest 20, EntityMappingTest 3, PostgresWorkflowTest 42,
NavSchedulerTest 11, SchemaMetadataTest 3, ExecutionServiceTest 23, NavServiceTest 10, OutboxServiceTest 6,
PricingServiceTest 12, ReceiptProcessingServiceTest 7, ReceiptValidationServiceTest 8, RuleEngineServiceTest 36.

Verified by the DB tests: all five order types; successful exchange (both legs); rejected exchange (below destination
minimum, more shares than held); forced destination-leg failure -> source debit, confirmation, history and outbox all
rolled back and the retry succeeds; insufficient holdings for R01/R02/R03; two redemptions of one holding; concurrent
execution of one order (confirmed once); concurrent redemptions never overdraw; two orders creating the same new position at
once; rounding (DOWN / HALF_UP); duplicate execution; missing NAV stays `WAITING_FOR_NAV`; 409 for an unresolved earlier
date; scheduler (SQL-loaded NAV history, range +/-10%, never overwrites, never bootstraps, weekend safe).

## 9. Suggested Bitbucket commit message

```
Implement pricing, final validation and atomic execution (Milestone 4)

- Price purchase, redemption by amount/shares, full liquidation and exchange (BigDecimal, DOWN/HALF_UP rules)
- Execute each order in one transaction: row + position locks, Drools final validation on actual holdings,
  confirmed order, exchange child, position master, history and outbox written atomically
- Missing NAV leaves orders WAITING_FOR_NAV; failures roll back both exchange legs
- Add POST /api/phases/execute; remove POST /api/phases/nav and the NAV bootstrap (initial NAV via SQL)
```
