# Fund Company Backend - Milestone 4: order processing, NAV, pricing and atomic execution

Spring Boot backend for the Fund Company side of FundLink, built incrementally on the single branch `milestone-1`.
Files of milestones that are not implemented yet contain just their `package` declaration (see
`MILESTONE-1-CHECKLIST.md`).

## Scope

Milestone 1 - inbound order processing, Drools receipt-stage validation for all five order types (P01 purchase, R01
redemption by amount, R02 redemption by shares, R03 full liquidation, E01 exchange), order status history, ACK and
rejection records in the outbox. A valid order stops at `WAITING_FOR_NAV`.

Milestones 2 and 3 - NAV generation (previous trading day NAV x (1 + random change within +/-fluctuation)), the
automatic 4 PM scheduler, NAV retrieval.

Milestone 4 (this milestone) - pricing, final post-NAV validation and atomic execution:

* `PricingService` prices all five order types with `BigDecimal` (see "Pricing and rounding").
* `ExecutionService` runs every order in **one database transaction**: it locks the order row (`SELECT ... FOR UPDATE`)
  and the affected position rows (in account, security order), prices the order, validates it with Drools **against the
  locked actual holdings**, then writes status history, the confirmed order (and the exchange child), every position
  change and the confirmation outbox record together.
* A business failure (for example insufficient holdings) stores `REJECTED`, history and a rejection outbox record and
  changes no holding. A missing NAV is never a rejection: the order stays `WAITING_FOR_NAV`. A technical failure rolls
  the whole order back (both exchange legs) and leaves it `WAITING_FOR_NAV`, so it can be retried.
* `POST /api/phases/execute?date=...` triggers execution manually (recovery and testing); the 4 PM scheduler runs the same execution right after NAV generation.

Initial NAV values are managed with SQL (there is no NAV bootstrap and no NAV trigger endpoint any more).
Not implemented yet: daily positions, reconciliation, ActiveMQ, webhooks. Every outgoing message is stored in the outbox
as `PENDING` and never sent.

Order lifecycle: `RECEIVED` -> `VALIDATED` -> `WAITING_FOR_NAV` -> `PRICED` -> `CONFIRMED`, or `REJECTED` at the receipt
stage or at the final stage. Receipt-stage rules: valid order type, no already-confirmed duplicate, distributor account
and security exist and are active, the child row matches the order type, positive amount/shares, order currency equals
security currency, purchase amount meets the minimum investment, exchange destination exists, differs from the source,
same fund family and currency. Final-stage rules (Drools, after the NAV exists and under the position lock): requested
shares/value do not exceed actual holdings, full liquidation needs non-zero holdings, units and amount do not round to
zero, an exchange meets the destination minimum investment.

## Pricing and rounding

Scales: NAV 6, units 8, amount 4.

| Order | Units | Amount |
|---|---|---|
| P01 purchase | amount / NAV, rounded **DOWN** | the amount |
| R01 redemption by amount | amount / NAV, rounded **HALF_UP** | the amount |
| R02 redemption by shares | the shares | shares x NAV, HALF_UP |
| R03 full liquidation | all actual holdings | holdings x NAV, HALF_UP |
| E01 exchange | source: the shares; destination: proceeds / destination NAV, rounded **DOWN** | proceeds = shares x source NAV, HALF_UP |

Both legs of an exchange (source debit, destination credit) are applied in the same transaction.

## Stack

| Item | Version |
|---|---|
| Spring Boot | 4.0.6 |
| Java | 17 target |
| Maven | 3.9.x |
| Spring Data JPA / Hibernate | Boot-managed, `ddl-auto=validate` |
| PostgreSQL | 14+ (tested on 18) |
| Drools (`drools-engine`) | 10.2.0 |
| springdoc-openapi | 3.0.3 |

Package: `com.dtcc.intern.demo` (`controller`, `service`, `repository`, `entity`, `dto`, `config`, `exception`;
`scheduler`). Rules: `src/main/resources/rules/`.

## Database

The application never creates or changes tables (`ddl-auto=validate`, `sql.init.mode=never`). The final schema and
sample data live in `src/main/resources/db/` as **reference scripts, never run automatically**. Run them yourself, once,
in an empty database: `01` schema, `02` seed, `03` integration checks. `99-verification-readonly.sql` holds read-only
queries.

Seed: 8 securities (`US0000000010` ... `US0000000085`), 4 distributor accounts (`ACC0122`, `ACC0576`, `ACC0233`,
`ACC0811`), 6 orders with references `20261221000000001` ... `006` and trade date **2026-12-17** (the trade date is
stored in `trade_date`, never derived from the reference).

## Configuration (environment variables, nothing is committed)

| Variable | Meaning |
|---|---|
| `FC_DB_URL` | JDBC URL, e.g. `jdbc:postgresql://localhost:5432/<database>` |
| `FC_DB_USER` | database user |
| `FC_DB_PASSWORD` | database password |
| `fc.manual-endpoints.enabled` | property, default `true`: registers `POST /api/phases/receipt` and `POST /api/phases/execute` |
| `fc.nav.fluctuation` | property, default `0.10`: NAV = previous trading day NAV x (1 + f), f random in [-0.10, +0.10] |
| `fc.scheduler.enabled` | property, default `false`: enables the automatic NAV-then-execution scheduler |
| `fc.scheduler.cron` | property, default `0 0 16 * * MON-FRI` (4 PM on weekdays) |
| `fc.scheduler.zone` | property, default `America/New_York`: zone of the cron and of the business date |

## Build and run

```
mvn clean test
mvn package
java -jar target/fc-backend.jar
```

Swagger UI: `http://localhost:8080/swagger-ui/index.html`

## Endpoints

Manual testing triggers (registered while `fc.manual-endpoints.enabled=true`). NAV has no trigger: the 4 PM scheduler generates it and `GET /api/query/nav` reads it:

| Endpoint | Required | Optional | Result |
|---|---|---|---|
| `POST /api/phases/receipt` | `date` | - | `PhaseResult`: receipt-validate every `RECEIVED` order of the trade date |
| `POST /api/phases/execute` | `date` | - | `PhaseResult` (`counts`: `confirmed`, `rejected`, `stillWaitingForNav`, `skipped`, `failed`): price, finally validate and atomically execute every `WAITING_FOR_NAV` order of the trade date in `received_at` order. 409 while an earlier trade date still has unresolved orders |

Read-only queries (paging defaults: `page=0`, `size=50`, size 1-200):

| Endpoint | Required | Optional | Result |
|---|---|---|---|
| `GET /api/query/orders` | - | `date`, `status`, `page`, `size` | `PageResponse<OrderResponse>` |
| `GET /api/query/orders/{referenceId}` | `referenceId` | - | `OrderResponse` (all order details), 404 if unknown |
| `GET /api/query/orders/{referenceId}/history` | `referenceId` | - | list of status changes, 404 if the order is unknown |
| `GET /api/query/nav` | `date` | `securityId` | list of `{securityId, navDate, navValue}`; all securities of the date when `securityId` is omitted; not paged |
| `GET /api/query/confirmed-orders` | - | `date` (trade date), `referenceId`, `page`, `size` | `PageResponse<ConfirmationResponse>`: nav, units, amount and, for exchanges, `destinationSecurityId`, `destinationNav`, `destinationUnits` |
| `GET /api/query/positions` | - | `distAccId`, `securityId`, `page`, `size` | `PageResponse<PositionResponse>`: current holdings |
| `GET /api/query/inbox` | - | `messageType`, `status`, `page`, `size` | `PageResponse<InboxResponse>` |
| `GET /api/query/outbox` | - | `messageType`, `deliveryStatus`, `page`, `size` | `PageResponse<OutboxResponse>` |

Status codes: 200 success, 400 invalid input, 404 record not found, 409 processing conflict or incomplete prerequisite
(`PhaseBlockedException`), 500 unexpected technical failure (logged internally; the response carries a safe, generic
message). Every other `/api/phases/*`, `/api/recon` and query endpoint is a later milestone and returns 404. Generating NAV
does not change any order; orders are priced and executed only by `POST /api/phases/execute`.

## Scheduled NAV generation and execution

With `fc.scheduler.enabled=true`, `NavScheduler` runs at `fc.scheduler.cron` for today's date (in `fc.scheduler.zone`):
1. `NavService.generateNav` posts the day's NAV. NAV = previous trading day NAV x (1 + random change within
   +/-`fc.nav.fluctuation`); it never overwrites a posted NAV and never creates missing history: a security with no previous
   trading day NAV is skipped and logged. **Load the initial NAV rows with SQL** (see `MILESTONE-4-CHECKLIST.md`).
2. Only after step 1 has returned, `ExecutionService.executeTradeDate` prices and confirms the day's `WAITING_FOR_NAV` orders
   (the same code as `POST /api/phases/execute`: final Drools validation, atomic position update, missing NAV leaves the order
   `WAITING_FOR_NAV`, business rejection, rollback, duplicate-execution protection). If step 1 fails (non-trading day,
   database down) step 2 is skipped.

Receipt validation stays a manual step. A failed or blocked run is logged and repeated safely by the next run or by
`POST /api/phases/execute`. Daily positions are not created. The scheduler is off by default.

## Swagger verification

Against a disposable database prepared with the seed, plus the NAV rows of `MILESTONE-4-CHECKLIST.md` (SQL):

1. `POST /api/phases/receipt?date=2026-12-17` -> `validated: 6`, `rejected: 0`.
2. `POST /api/phases/execute?date=2026-12-17` -> `confirmed: 5`, `rejected: 1`, `stillWaitingForNav: 0`.
3. `GET /api/query/orders?date=2026-12-17&status=CONFIRMED` -> 5 orders; `status=REJECTED` -> `20261221000000006` (exchange, rejected with `FC_SHARES_ACTUAL` because the liquidation of `...005` emptied the holding first).
4. `GET /api/query/orders/20261221000000001/history` -> `RECEIVED`, `VALIDATED`, `WAITING_FOR_NAV`, `PRICED`, `CONFIRMED`.
5. `GET /api/query/outbox?messageType=CONFIRMATION` -> 5 `PENDING` rows; `messageType=REJECTION` -> 1.
6. Repeat step 2 -> `confirmed: 0`, `rejected: 0` (duplicate execution changes nothing).

The complete step list with expected database results is in `MILESTONE-4-CHECKLIST.md`.

## Tests

`mvn clean test` runs the unit and wiring tests (no database needed); the database tests are skipped.

The database tests (`PostgresWorkflowTest`, `SchemaMetadataTest`) need a **disposable** PostgreSQL database that already
holds the schema (scripts `01`, `02`, `03`). `PostgresWorkflowTest` **deletes all rows from the data tables and reloads
the seed before every test**, so never point it at a development or shared database. It also refuses to run unless the
database name contains `test`. Set:

```
FC_TEST_DB_URL=jdbc:postgresql://localhost:5432/<disposable_test_database>
FC_TEST_DB_USER=<user>
FC_TEST_DB_PASSWORD=<password>
FC_TEST_DB_CONFIRM_DISPOSABLE=YES
```

`SchemaMetadataTest` is read-only (compares mapped columns with the PostgreSQL catalog) and needs only the first three.
The context tests also need `FC_DB_URL`/`FC_DB_USER`/`FC_DB_PASSWORD`; pointing them at the same disposable database is fine.

## Project skeleton script

`create-files.ps1` recreates the empty package skeleton of the full project (never overwrites existing files).
