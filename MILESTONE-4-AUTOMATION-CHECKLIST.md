# Milestone 4 (part 2) checklist - scheduled NAV-to-execution workflow and query endpoints

Branch `milestone-1`, on top of `f4ab0a2` (Milestone 4: pricing and execution). Copy **whole files**. Nothing is deleted and
no configuration or schema changes. Do not implement daily positions, reconciliation, ActiveMQ or webhooks yet.

## Modified files (replace; all under `src/...`)
Main (`src/main/java/com/dtcc/intern/demo/`):
- `scheduler/NavScheduler.java` - after NAV generation it calls `ExecutionService.executeTradeDate(today)`; constructor is now `(NavService, ExecutionService, Clock, zone)`
- `controller/QueryController.java` - new `GET /api/query/confirmed-orders` and `GET /api/query/positions`
- `service/QueryService.java` - new `confirmedOrders` and `positions`; constructor takes `ConfirmedOrderRepository` and `PositionRepository`
- `repository/ConfirmedOrderRepository.java` - paged `searchConfirmations`/`findConfirmationPage` replaces the unused `findConfirmation`
- `repository/PositionRepository.java` - paged `search`/`findPage`
- `dto/ConfirmationResponse.java` - now also carries `tradeDate`, `distAccId`, `securityId`
- `dto/PositionResponse.java` - was an empty stub, now the holding DTO
- `config/OpenApiConfig.java` (description text only), `src/main/resources/application.properties` (replaces `application.yml`, same values), `README.md`

Tests (`src/test/java/com/dtcc/intern/demo/`): `ApplicationWiringTest.java`, `PostgresWorkflowTest.java` (48 tests), `scheduler/NavSchedulerTest.java` (14).

New: `src/main/resources/application.properties`, this file. Removed: `src/main/resources/application.yml` (delete it in the office project; having both is confusing).

## Behaviour
- 4 PM run (`fc.scheduler.enabled=true`): (1) generate NAV, (2) only if (1) returned normally, execute the day's `WAITING_FOR_NAV` orders with the existing `ExecutionService` (no pricing or position logic is duplicated).
- NAV failure (non-trading day, database down) skips execution. Execution failure/block (`PhaseBlockedException`, technical failure) is logged, never thrown; the order stays `WAITING_FOR_NAV`; the next run or `POST /api/phases/execute?date=` retries.
- Missing NAV leaves orders `WAITING_FOR_NAV`; business rejection, rollback and duplicate-execution prevention are unchanged. Receipt validation stays manual.
- `POST /api/phases/execute` is kept for recovery and testing.

## Swagger verification (`http://localhost:8080/swagger-ui.html`, disposable/test database only)
1. Load the seed, then NAV for the previous trading day of the date you test (SQL, see `MILESTONE-4-CHECKLIST.md`). For a quick check set `UPDATE FC_inbound_orders_master_tbl SET trade_date = <today in New York>` and insert NAV for the previous weekday.
2. Start with `fc.scheduler.enabled=true` and e.g. `fc.scheduler.cron="0 * * * * *"` (every minute) for the test.
3. `POST /api/phases/receipt?date=<today>` -> `validated 6`.
4. Wait for the next minute; log shows `Scheduled NAV generation ... finished` then `Scheduled execution ... confirmed=5, rejected=1`.
5. `GET /api/query/confirmed-orders?date=<today>` -> 5 rows with nav/units/amount. `?referenceId=20261221000000006` -> 0 rows (it was rejected). `?size=2&page=1` pages. For an exchange order the row has `destinationSecurityId`, `destinationNav`, `destinationUnits`.
6. `GET /api/query/positions?distAccId=ACC0122` -> its holdings; add `securityId=` to narrow.
7. Next minute's run: `confirmed=0, rejected=0` (no duplicate execution). Then set `fc.scheduler.enabled=false` again.

## SQL checks
```sql
SELECT status, COUNT(*) FROM FC_inbound_orders_master_tbl GROUP BY status;                       -- CONFIRMED 5, REJECTED 1
SELECT COUNT(*) FROM FC_confirmed_orders_master_tbl;                                             -- 5
SELECT COUNT(*) FROM FC_message_outbox_tbl WHERE message_type = 'CONFIRMATION';                  -- 5
SELECT COUNT(*) FROM FC_position_master_tbl WHERE current_units < 0;                             -- 0
SELECT reference_id, COUNT(*) FROM FC_confirmed_orders_master_tbl GROUP BY 1 HAVING COUNT(*) > 1; -- no rows
```

## Verification done (disposable PostgreSQL 18.7 on the development machine; office database never touched)
- `mvn test` with the disposable DB: 192 tests, 0 failures, 0 errors, 0 skipped (13 classes).
- New tests: scheduled NAV-to-execution with rerun/restart, missing NAV then later completion, non-trading day, rollback then manual recovery, `confirmed-orders` and `positions` filters/paging/exchange destination, scheduler order and skip behaviour (mock-based).
- Live run of the application with the scheduler firing every minute: first tick generated 8 NAV and executed 0 orders; after `POST /api/phases/receipt` the next tick confirmed 5 and rejected 1; the following tick did nothing.

## Bitbucket commit message
`Run order execution after the scheduled NAV generation and add confirmed-order and position queries`
