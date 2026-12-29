# Milestone 3 - file checklist

Scope: automatic NAV generation at 4 PM on business days with Spring's scheduler. The scheduler only calls the existing
`NavService.generateNav`; pricing, execution, confirmation and daily positions are not scheduled yet. No database change.

## Newly implemented (previously package-only stubs)

- [ ] `config/SchedulerConfig.java`
- [ ] `scheduler/NavScheduler.java`
- [ ] `test: scheduler/NavSchedulerTest.java`
- [ ] `MILESTONE-3-CHECKLIST.md` (new)

## Modified

- [ ] `config/AppConfig.java` (adds the injectable `Clock` bean)
- [ ] `src/main/resources/application.yml` (`fc.scheduler.cron` and `fc.scheduler.zone`)
- [ ] `README.md`
- [ ] `test: ApplicationWiringTest.java` (wording only)

## Still stubs (later milestones)

`PricingService`, `ExecutionService`, `PositionService`, `EndOfDayService`, `ReconciliationService`,
`ReconciliationController`, and the confirmation/position/reconciliation entities, repositories and DTOs.
