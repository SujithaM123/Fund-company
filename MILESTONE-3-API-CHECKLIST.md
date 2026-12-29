# Milestone 3 + API simplification - office sync checklist

Brings an office project that is at **commit `1161588`** (Milestone 2: NAV simulation) up to the **latest commit of branch
`milestone-1`**, which contains two further commits:

1. `e401ce9` Add scheduled 4 PM NAV generation (Milestone 3)
2. the API simplification commit (this file is part of it)

Everything is a whole-file replacement: copy each file below from GitHub over the office file, no line-by-line editing.
All paths are relative to the project root and are on branch `milestone-1` of `https://github.com/SujithaM123/Fund-company`
(open a file with `https://github.com/SujithaM123/Fund-company/blob/milestone-1/<path>`, or `git diff 1161588..milestone-1 --stat`).
Java package: `com.dtcc.intern.demo` = `src/main/java/com/dtcc/intern/demo/`. No database, schema or seed change.

## 1. Newly implemented Java files (one-line package stubs on the office laptop today)

| Path | What it is |
|---|---|
| `src/main/java/com/dtcc/intern/demo/scheduler/NavScheduler.java` | 4 PM weekday NAV generation; only calls `NavService.generateNav`, never bootstraps |
| `src/main/java/com/dtcc/intern/demo/config/SchedulerConfig.java` | enables Spring scheduling only when `fc.scheduler.enabled=true` |

## 2. Existing Java files to replace

| Path | Change |
|---|---|
| `src/main/java/com/dtcc/intern/demo/config/AppConfig.java` | adds the injectable `Clock` bean |
| `src/main/java/com/dtcc/intern/demo/config/OpenApiConfig.java` | API description text |
| `src/main/java/com/dtcc/intern/demo/controller/PhaseController.java` | `POST /api/phases/nav` reports bootstrap counts in `messages`; stale comment removed |
| `src/main/java/com/dtcc/intern/demo/controller/QueryController.java` | adds `GET /api/query/orders/{referenceId}`; orders list only `date`, `status`, `page`, `size`; NAV query needs `date`, optional `securityId`, returns a list; inbox/outbox lose their date filters |
| `src/main/java/com/dtcc/intern/demo/service/QueryService.java` | matching service methods (`order`, simplified `orders`, `nav`, `inbox`, `outbox`) |
| `src/main/java/com/dtcc/intern/demo/repository/InboundOrderRepository.java` | order list by date/status only; new `findOrderResponse(referenceId)` |
| `src/main/java/com/dtcc/intern/demo/repository/NavRepository.java` | `findForDate(date, securityId)` replaces the paged search |
| `src/main/java/com/dtcc/intern/demo/repository/MessageInboxRepository.java` | no date filter |
| `src/main/java/com/dtcc/intern/demo/repository/OutboxRepository.java` | no date filter |
| `src/main/java/com/dtcc/intern/demo/exception/GlobalExceptionHandler.java` | only `PhaseBlockedException` is 409; `IllegalStateException` is now a logged, safe 500; mistyped parameters answer `Invalid value for parameter 'x'`; 5xx bodies never carry exception text |

## 3. Configuration changes

| Path | Change |
|---|---|
| `src/main/resources/application.yml` | under `fc.scheduler`: `enabled: false` (unchanged default), new `cron: "0 0 16 * * MON-FRI"` and `zone: America/New_York` |
| `README.md` | endpoint tables, scheduler section, Swagger steps (documentation only) |

No new Maven dependency (`pom.xml` unchanged). Properties: `fc.scheduler.enabled` (default `false`), `fc.scheduler.cron`,
`fc.scheduler.zone`, existing `fc.nav.fluctuation` and `fc.nav.bootstrap.*`, `fc.manual-endpoints.enabled`.
To run the 4 PM scheduler in the office: set `fc.scheduler.enabled=true` (for example `--fc.scheduler.enabled=true`).

## 4. Test files (kept separate)

| Path | Status |
|---|---|
| `src/test/java/com/dtcc/intern/demo/scheduler/NavSchedulerTest.java` | new (replaces the stub), 11 tests with a fixed clock |
| `src/test/java/com/dtcc/intern/demo/controller/ControllerTest.java` | replace |
| `src/test/java/com/dtcc/intern/demo/ApplicationWiringTest.java` | replace |
| `src/test/java/com/dtcc/intern/demo/PostgresWorkflowTest.java` | replace (adds order-by-reference, listing, inbox/outbox, NAV and scheduler database tests) |

## 5. Documentation files added

`MILESTONE-3-CHECKLIST.md` (from `e401ce9`) and this `MILESTONE-3-API-CHECKLIST.md`.

## 6. Files that remain unchanged since 1161588

Everything not listed above, including `NavService`, `Nav`, `NavResponse`, `NavBootstrapProperties`, all M1 entities, DTOs,
rules (`*.drl`), `pom.xml`, `db/*.sql`, `.gitignore`, `create-files.ps1`, `SchemaMetadataTest`, `EntityMappingTest`,
`NavServiceTest` and the other service tests. The pricing, execution, position, reconciliation and `EndOfDayService` files
stay one-line stubs.

## 7. Final API (Milestones 1-3)

| Endpoint | Required | Optional | Notes |
|---|---|---|---|
| `POST /api/phases/receipt` | `date` | - | testing trigger |
| `POST /api/phases/nav` | `date` | `bootstrap`, `fluctuation`, `seed` | testing trigger; same service as the scheduler |
| `GET /api/query/orders` | - | `date`, `status`, `page`=0, `size`=50 | |
| `GET /api/query/orders/{referenceId}` | `referenceId` | - | new; 404 if unknown |
| `GET /api/query/orders/{referenceId}/history` | `referenceId` | - | 404 if unknown |
| `GET /api/query/nav` | `date` | `securityId` | list, not paged |
| `GET /api/query/inbox` | - | `messageType`, `status`, `page`, `size` | |
| `GET /api/query/outbox` | - | `messageType`, `deliveryStatus`, `page`, `size` | |

Removed parameters: orders list `orderType`, `distAccId`, `securityId`, `messageId`; inbox `receivedDate`; outbox
`createdFrom`, `createdTo`; NAV `page`, `size`. Status codes: 200, 400 invalid input, 404 not found, 409
`PhaseBlockedException`, 500 safe generic message.

## 8. Swagger steps with the actual seed data

Use a disposable database loaded with `01`, `02` (and optionally `03`) from `src/main/resources/db/`. Swagger UI:
`http://localhost:8080/swagger-ui/index.html`. Trade date of the six seed orders: `2026-12-17` (Thursday).

| # | Input | Expected result |
|---|---|---|
| 1 | `POST /api/phases/receipt?date=2026-12-17` | 200; `counts.validated = 6`, `rejected = 0` |
| 2 | `GET /api/query/orders` (no parameters) | 200; `totalElements = 6`, `page = 0`, `size = 50` |
| 3 | `GET /api/query/orders?date=2026-12-17&status=WAITING_FOR_NAV` | 200; 6 orders, first `20261221000000001` |
| 4 | `GET /api/query/orders/20261221000000001` | 200; `orderTypeCode P01`, `distAccId ACC0122`, `securityId US0000000010`, `amount 10000`, `currencyCode USD`, `status WAITING_FOR_NAV` |
| 5 | `GET /api/query/orders/20261221000000004` | 200; `R02`, `shares 75.5` |
| 6 | `GET /api/query/orders/20261221000000006` | 200; `E01`, `destinationSecurityId US0000000028`, `shares 30` |
| 7 | `GET /api/query/orders/NOPE` | 404; `message = "Order not found: NOPE"` |
| 8 | `GET /api/query/orders/20261221000000006/history` | 200; `RECEIVED`, `VALIDATED`, `WAITING_FOR_NAV` |
| 9 | `GET /api/query/orders?size=500` | 400 (size must be 1-200) |
| 10 | `GET /api/query/orders?date=17-12-2026` | 400; `Invalid value for parameter 'date'` |
| 11 | `GET /api/query/inbox` | 200; `totalElements = 2` (`MSG001` `PROCESSED`, `orderStatusCounts.WAITING_FOR_NAV = 6`, and the position snapshot) |
| 12 | `GET /api/query/outbox?messageType=ACK` | 200; 6 rows, all `deliveryStatus PENDING`; `messageType=REJECTION` -> 0 rows |
| 13 | `POST /api/phases/nav?date=2026-12-17` | 200; `generated 0`, `skippedMissingPreviousNav 8`; `fc_nav_tbl` still empty (no automatic bootstrap) |
| 14 | `POST /api/phases/nav?date=2026-12-17&bootstrap=true&fluctuation=0&seed=1` | 200; `generated 8`; `messages[1] = "Bootstrap: 8 created, 0 already existing"` |
| 15 | `GET /api/query/nav?date=2026-12-17` | 200; 8 rows ordered by security id; with `fluctuation=0` the values equal the 2026-12-16 NAVs: `US0000000010` 10, `US0000000028` 20, `US0000000036` 25, the other five 10 |
| 16 | `GET /api/query/nav?date=2026-12-17&securityId=US0000000028` | 200; one row, `navValue 20` |
| 17 | `POST /api/phases/nav?date=2026-12-17&fluctuation=0.5&seed=2` | 200; `generated 0`, `alreadyExisting 8`; step 16 still returns 20 (never overwritten) |
| 18 | `GET /api/query/nav` (no date) | 400 |
| 19 | `POST /api/phases/nav?date=2026-12-19` (Saturday) | 400 (not a trading day) |
| 20 | `POST /api/phases/nav?date=2026-12-17&fluctuation=1` | 400 (fluctuation must be >= 0 and < 1) |

Scheduler check (any weekday): start with `--fc.scheduler.enabled=true "--fc.scheduler.cron=*/10 * * * * MON-FRI"` and, after a
manual bootstrap/NAV for the previous trading day, watch the log. Expected log lines: first tick
`finished: {generated=0, ..., skippedMissingPreviousNav=8}` while no previous NAV exists (with WARN lines naming each
security), then `generated=8`, then `alreadyExisting=8` on every later tick. Use the normal 4 PM cron in the office.

## 9. Expected database results

After steps 1 and 14 on the seed database:

| Table | Expected |
|---|---|
| `fc_inbound_orders_master_tbl` | 6 rows, all `WAITING_FOR_NAV` (NAV generation never changes orders) |
| `fc_order_status_history_tbl` | 18 rows (3 per order) |
| `fc_message_outbox_tbl` | 6 `ACK` rows, `delivery_status = PENDING`, `retry_count = 0` |
| `fc_message_inbox_tbl` | `MSG001` `PROCESSED` |
| `fc_nav_tbl` | 16 rows: 8 for `2026-12-16` (bootstrap) and 8 for `2026-12-17`; after step 17 still 16, values unchanged |
| `fc_confirmed_orders_*`, `fc_position_*`, `fc_recon_result_tbl` | unchanged (seed values), nothing written |

## 10. Actual test results (this commit)

Environment: JDK 19, Maven 3.9.9, Spring Boot 4.0.6, disposable local PostgreSQL 18.7 (database `fc_test`, loaded with
`01` + `02` + `03`; not the office database).

| Run | Tests | Failed | Skipped |
|---|---|---|---|
| `mvn clean test` with the disposable database (all database integration tests) | 130 | 0 | 0 |
| `mvn clean test` without any database variables | 130 | 0 | 27 (the 3 database test classes) |

Per class (with database): `ApplicationWiringTest` 2, `ControllerTest` 19, `EntityMappingTest` 3,
`PostgresWorkflowTest` 24, `NavSchedulerTest` 11, `SchemaMetadataTest` 3, `NavServiceTest` 11, `OutboxServiceTest` 6,
`ReceiptProcessingServiceTest` 7, `ReceiptValidationServiceTest` 8, `RuleEngineServiceTest` 36.
Live scheduler check with a temporary 10-second cron against the same database: tick 1 skipped all 8 securities (no
previous NAV, nothing bootstrapped), tick 2 generated 8 NAVs from the previous trading day, tick 3 found 8 already existing
and wrote nothing. The committed cron stays `0 0 16 * * MON-FRI` in `America/New_York`.
Database tests in the office: set `FC_TEST_DB_URL`, `FC_TEST_DB_USER`, `FC_TEST_DB_PASSWORD`,
`FC_TEST_DB_CONFIRM_DISPOSABLE=YES` for a disposable `*test*` database only (see README).

## 11. Suggested Bitbucket commit message

```
Add 4 PM NAV scheduler and simplify query APIs

- NavScheduler (fc.scheduler.enabled/cron/zone) generates NAV via NavService; no automatic bootstrap
- GET /api/query/orders/{referenceId}; orders list by date and status only
- GET /api/query/nav requires date, optional securityId, unpaged
- inbox/outbox date filters removed
- POST /api/phases/nav reports bootstrap counts
- only PhaseBlockedException is 409; unexpected errors are a safe 500
```
