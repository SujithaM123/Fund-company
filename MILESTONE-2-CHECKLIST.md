# Milestone 2 - file checklist

Branch `milestone-1` (milestone 2 is added as one further commit on top of milestone 1). Scope: NAV simulation and NAV
retrieval. NAV for a date = previous trading day's NAV x (1 + random change within +/-`fc.nav.fluctuation`), one NAV per
security and date, never overwritten, weekday-only trading calendar. Orders are not priced or executed yet: valid orders
still stop at `WAITING_FOR_NAV`.

## Newly implemented (previously package-only stubs)

- [ ] `config/NavBootstrapProperties.java`
- [ ] `dto/NavResponse.java`
- [ ] `entity/Nav.java`
- [ ] `repository/NavRepository.java`
- [ ] `service/NavService.java`
- [ ] `test: service/NavServiceTest.java`
- [ ] `config/AppConfig.java` (registers `NavBootstrapProperties`; the injectable `Clock` arrives with the scheduler)

## Modified (milestone 1 files)

- [ ] `controller/PhaseController.java` (adds `POST /api/phases/nav`)
- [ ] `controller/QueryController.java` (adds `GET /api/query/nav`)
- [ ] `service/QueryService.java` (adds `nav(...)`, injects `NavRepository`)
- [ ] `src/main/resources/application.yml` (adds `fc.nav.*`)
- [ ] `README.md`
- [ ] `test: controller/ControllerTest.java`, `ApplicationWiringTest.java`, `SchemaMetadataTest.java` (11 mapped tables)

## Still stubs (later milestones)

`SchedulerConfig`, `NavScheduler`, `PricingService`, `ExecutionService`, `PositionService`, `EndOfDayService`,
`ReconciliationService`, the confirmation/position/reconciliation entities, repositories and DTOs, and their tests.
