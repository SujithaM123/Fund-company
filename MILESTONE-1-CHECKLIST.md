# Milestone 1 - file checklist

Branch `milestone-1`. Scope: project setup, inbound order processing, Drools receipt-stage validation for the five order
types (P01, R01, R02, R03, E01), order status and status history, ACK and rejection outbox records. A valid order
stops at `WAITING_FOR_NAV`.

Legend: **filled** files contain the milestone implementation. **Stub** files exist only to show the final project
structure: they contain nothing but their `package` declaration and are filled in the milestone named next to them.

## Filled in this milestone

### Main Java (51)

- [ ] `FundCompanyApplication.java`
- [ ] `config/OpenApiConfig.java`
- [ ] `controller/PhaseController.java`
- [ ] `controller/QueryController.java`
- [ ] `dto/AccountFact.java`
- [ ] `dto/AckPayload.java`
- [ ] `dto/ErrorResponse.java`
- [ ] `dto/HoldingFact.java`
- [ ] `dto/InboundOrderView.java`
- [ ] `dto/InboxResponse.java`
- [ ] `dto/OrderFact.java`
- [ ] `dto/OrderResponse.java`
- [ ] `dto/OutboxResponse.java`
- [ ] `dto/PageResponse.java`
- [ ] `dto/PhaseResult.java`
- [ ] `dto/RejectionPayload.java`
- [ ] `dto/SecurityFact.java`
- [ ] `dto/StatusHistoryResponse.java`
- [ ] `dto/ValidationResult.java`
- [ ] `entity/ConfirmedOrderMaster.java`
- [ ] `entity/DeliveryStatus.java`
- [ ] `entity/DistributorAccount.java`
- [ ] `entity/InboundOrderAmountChild.java`
- [ ] `entity/InboundOrderExchangeChild.java`
- [ ] `entity/InboundOrderMaster.java`
- [ ] `entity/InboundOrderSharesChild.java`
- [ ] `entity/InboxStatus.java`
- [ ] `entity/MessageInbox.java`
- [ ] `entity/MessageOutbox.java`
- [ ] `entity/OrderStatus.java`
- [ ] `entity/OrderStatusHistory.java`
- [ ] `entity/OrderTypeCode.java`
- [ ] `entity/OutboxEventType.java`
- [ ] `entity/Security.java`
- [ ] `exception/GlobalExceptionHandler.java`
- [ ] `exception/PhaseBlockedException.java`
- [ ] `exception/ResourceNotFoundException.java`
- [ ] `exception/RuleCode.java`
- [ ] `repository/ConfirmedOrderRepository.java`
- [ ] `repository/Ids.java`
- [ ] `repository/InboundOrderRepository.java`
- [ ] `repository/MasterDataRepository.java`
- [ ] `repository/MessageInboxRepository.java`
- [ ] `repository/OrderStatusHistoryRepository.java`
- [ ] `repository/OutboxRepository.java`
- [ ] `repository/Paging.java`
- [ ] `service/OutboxService.java`
- [ ] `service/QueryService.java`
- [ ] `service/ReceiptProcessingService.java`
- [ ] `service/ReceiptValidationService.java`
- [ ] `service/RuleEngineService.java`

### Test Java (10)

- [ ] `test: ApplicationWiringTest.java`
- [ ] `test: PostgresWorkflowTest.java`
- [ ] `test: RecordingTransactionManager.java`
- [ ] `test: SchemaMetadataTest.java`
- [ ] `test: controller/ControllerTest.java`
- [ ] `test: entity/EntityMappingTest.java`
- [ ] `test: service/OutboxServiceTest.java`
- [ ] `test: service/ReceiptProcessingServiceTest.java`
- [ ] `test: service/ReceiptValidationServiceTest.java`
- [ ] `test: service/RuleEngineServiceTest.java`

### Resources and build (14)

- [ ] `pom.xml`
- [ ] `.gitignore`
- [ ] `README.md`, `MILESTONE-1-CHECKLIST.md`, `create-files.ps1`
- [ ] `src/main/resources/application.yml` (milestone version: no NAV, daily-position or scheduler settings)
- [ ] `src/main/resources/rules/common-validation.drl`
- [ ] `src/main/resources/rules/purchase-validation.drl`
- [ ] `src/main/resources/rules/redemption-validation.drl`
- [ ] `src/main/resources/rules/exchange-validation.drl`
- [ ] `src/main/resources/db/01-postgresql-schema-REFERENCE-DO-NOT-AUTORUN.sql`
- [ ] `src/main/resources/db/02-postgresql-seed-REFERENCE-DO-NOT-AUTORUN.sql`
- [ ] `src/main/resources/db/03-postgresql-integration-checks-REFERENCE-DO-NOT-AUTORUN.sql`
- [ ] `src/main/resources/db/99-verification-readonly.sql`

Milestone-version notes: `PhaseController` exposes only `POST /api/phases/receipt`; `QueryController`/`QueryService` expose
only orders, order history, inbox and outbox; `OutboxService` records only ACK and REJECTION; `ConfirmedOrderRepository`
has only the duplicate check used by receipt validation. The four `.drl` files and `HoldingFact` are complete (the
post-NAV rules in them stay inactive until the execution milestone).

## Stubs - package declaration only, filled in later milestones

### Main Java (30)

- [ ] `config/AppConfig.java`
- [ ] `config/NavBootstrapProperties.java`
- [ ] `config/SchedulerConfig.java`
- [ ] `controller/ReconciliationController.java`
- [ ] `dto/ConfirmationPayload.java`
- [ ] `dto/ConfirmationResponse.java`
- [ ] `dto/DailyPositionResponse.java`
- [ ] `dto/NavResponse.java`
- [ ] `dto/PositionResponse.java`
- [ ] `dto/PricingResult.java`
- [ ] `dto/ReconResponse.java`
- [ ] `dto/ReconResultPayload.java`
- [ ] `dto/ReconRunResult.java`
- [ ] `entity/ConfirmedOrderExchangeChild.java`
- [ ] `entity/DailyPosition.java`
- [ ] `entity/FundlinkPosition.java`
- [ ] `entity/Nav.java`
- [ ] `entity/PositionMaster.java`
- [ ] `entity/ReconResult.java`
- [ ] `entity/ReconStatus.java`
- [ ] `repository/NavRepository.java`
- [ ] `repository/PositionRepository.java`
- [ ] `repository/ReconciliationRepository.java`
- [ ] `scheduler/NavScheduler.java`
- [ ] `service/EndOfDayService.java`
- [ ] `service/ExecutionService.java`
- [ ] `service/NavService.java`
- [ ] `service/PositionService.java`
- [ ] `service/PricingService.java`
- [ ] `service/ReconciliationService.java`

### Test Java (8)

- [ ] `test: scheduler/NavSchedulerTest.java`
- [ ] `test: service/EndOfDayServiceTest.java`
- [ ] `test: service/ExecutionServiceTest.java`
- [ ] `test: service/NavServiceTest.java`
- [ ] `test: service/PositionServiceTest.java`
- [ ] `test: service/PricingServiceTest.java`
- [ ] `test: service/QueryServiceTest.java`
- [ ] `test: service/ReconciliationServiceTest.java`

The complete implementation is kept separately and is not part of this branch.

## Verification before commit

- [ ] `mvn clean test` with no database: unit tests run, the three database test classes are skipped.
- [ ] `mvn clean test` with a disposable test database (see README): all tests pass.
- [ ] Application starts with `FC_DB_*` set; `/swagger-ui/index.html` loads; receipt flow in the README returns 6 validated.
- [ ] No credentials, `.env` files, `target/` or temporary files are tracked (`git ls-files`).
