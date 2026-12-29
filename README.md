# Fund Company Backend - Milestone 3: receipt-stage order processing, NAV simulation and scheduled NAV

Spring Boot backend for the Fund Company side of FundLink, built incrementally. **This branch (`milestone-1`) contains
only the first milestone**; the project structure is complete, and files for later milestones contain just their
`package` declaration (see `MILESTONE-1-CHECKLIST.md`).

## Scope of this milestone

Included: project setup, inbound order processing, Drools receipt-stage business validation for all five order types
(P01 purchase, R01 redemption by amount, R02 redemption by shares, R03 full liquidation, E01 exchange), order status
management, status history, and ACK / rejection records in the outbox.

A valid order **stops at `WAITING_FOR_NAV`**. Orders are read from PostgreSQL (inserted by the seed or manually);
every outgoing message is stored in the outbox as `PENDING` and never sent.

Not in this milestone: NAV generation, pricing, order execution, positions, daily positions, reconciliation, the
scheduler (disabled and absent), ActiveMQ, webhooks.

Order lifecycle used here: `RECEIVED` -> `VALIDATED` -> `WAITING_FOR_NAV`, or `RECEIVED` -> `REJECTED`.
Receipt-stage rules: valid order type, no already-confirmed duplicate, distributor account and security exist and are
active, the child row matches the order type, positive amount/shares, order currency equals security currency, purchase
amount meets the minimum investment, exchange destination exists, differs from the source, same fund family and
currency. Holdings-based checks belong to the post-NAV stage and arrive with the execution milestone, so for example
the seed exchange order `...006` is accepted here and only rejected later.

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
`scheduler` is a later milestone). Rules: `src/main/resources/rules/`.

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
| `fc.manual-endpoints.enabled` | property, default `true`: registers `POST /api/phases/receipt` and `POST /api/phases/nav` |
| `fc.nav.fluctuation` | property, default `0.10`: NAV = previous trading day NAV x (1 + f), f random in [-0.10, +0.10] |
| `fc.nav.bootstrap.prices.<securityId>` / `default-price` | property: initial NAV used only by the explicit bootstrap, by security id |
| `fc.scheduler.enabled` | property, default `false`: enables the automatic NAV scheduler |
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

Manual testing triggers (registered while `fc.manual-endpoints.enabled=true`; the 4 PM scheduler needs no endpoint):

| Endpoint | Required | Optional | Result |
|---|---|---|---|
| `POST /api/phases/receipt` | `date` | - | `PhaseResult`: receipt-validate every `RECEIVED` order of the trade date |
| `POST /api/phases/nav` | `date` | `bootstrap`, `fluctuation`, `seed` (simulation/testing controls; defaults come from configuration) | `PhaseResult`: one NAV per active security from the previous trading day's NAV; never overwrites; `bootstrap=true` first creates the previous day's demo NAV from `fc.nav.bootstrap.*` and reports its counts in `messages` |

Read-only queries (paging defaults: `page=0`, `size=50`, size 1-200):

| Endpoint | Required | Optional | Result |
|---|---|---|---|
| `GET /api/query/orders` | - | `date`, `status`, `page`, `size` | `PageResponse<OrderResponse>` |
| `GET /api/query/orders/{referenceId}` | `referenceId` | - | `OrderResponse` (all order details), 404 if unknown |
| `GET /api/query/orders/{referenceId}/history` | `referenceId` | - | list of status changes, 404 if the order is unknown |
| `GET /api/query/nav` | `date` | `securityId` | list of `{securityId, navDate, navValue}`; all securities of the date when `securityId` is omitted; not paged |
| `GET /api/query/inbox` | - | `messageType`, `status`, `page`, `size` | `PageResponse<InboxResponse>` |
| `GET /api/query/outbox` | - | `messageType`, `deliveryStatus`, `page`, `size` | `PageResponse<OutboxResponse>` |

Status codes: 200 success, 400 invalid input, 404 record not found, 409 processing conflict or incomplete prerequisite
(`PhaseBlockedException`), 500 unexpected technical failure (logged internally; the response carries a safe, generic
message). Every other `/api/phases/*`, `/api/recon` and query endpoint is a later milestone and returns 404. Generating NAV
does not change any order: pricing and execution of `WAITING_FOR_NAV` orders arrive with the execution milestone.

## Scheduled NAV generation

With `fc.scheduler.enabled=true`, `NavScheduler` calls `NavService.generateNav` for today's date (in `fc.scheduler.zone`) at
`fc.scheduler.cron`. It only generates NAV: nothing is priced, confirmed or executed, and daily positions are not created.
It uses the same logic as the manual endpoint (previous trading day NAV x (1 + random change within +/-`fc.nav.fluctuation`)),
never overwrites a posted NAV, and never bootstraps missing history: a security with no previous trading day NAV is skipped
and logged. A failed run is logged and can be repeated safely, by the next scheduled run or manually with
`POST /api/phases/nav`, which stays available for testing. The scheduler is off by default.

## Swagger verification

Against a database prepared with the seed:

1. `POST /api/phases/receipt?date=2026-12-17` -> `validated: 6`, `rejected: 0`.
2. `GET /api/query/orders?date=2026-12-17&status=WAITING_FOR_NAV` -> 6 orders. `GET /api/query/orders/20261221000000006` -> that one order (`E01`, destination `US0000000028`, 30 shares).
3. `GET /api/query/orders/20261221000000006/history` -> `RECEIVED`, `VALIDATED`, `WAITING_FOR_NAV`.
4. `GET /api/query/outbox?messageType=ACK` -> 6 rows, all `PENDING`.
5. `GET /api/query/inbox?messageType=ORDER_BATCH` -> `MSG001` `PROCESSED`, `orderStatusCounts.WAITING_FOR_NAV = 6`.
6. Repeat step 1 -> `validated: 0` (idempotent).

7. `POST /api/phases/nav?date=2026-12-17` (no NAV history yet) -> `generated: 0`, `skippedMissingPreviousNav: 8`; nothing is bootstrapped automatically.
8. `POST /api/phases/nav?date=2026-12-17&bootstrap=true&seed=42` -> `generated: 8`, `messages[1]` = `Bootstrap: 8 created, 0 already existing`.
9. `GET /api/query/nav?date=2026-12-17` -> 8 rows; add `&securityId=US0000000028` -> 1 row. Repeat step 8 without bootstrap -> `generated: 0`, `alreadyExisting: 8` (no overwrite).

Step 1 changes rows. To repeat the demonstration, reset the six orders to `RECEIVED` and delete their history and outbox
rows in a disposable database.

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
