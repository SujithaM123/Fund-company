# create-files.ps1
# Creates the empty skeleton (package declarations only) of the Fund Company backend (PostgreSQL / Spring Data JPA).
# Run from the project root:  powershell -ExecutionPolicy Bypass -File .\create-files.ps1
# Existing files are never overwritten. Relative paths only. pom.xml, application.yml and the SQL scripts are NOT created.
# The SQL scripts in src/main/resources/db are the FINAL office scripts (01 schema, 02 seed, 03 integration checks, 99 read-only checks):
# copy them from the office files; this script never creates or runs SQL, and never touches a database.

$ErrorActionPreference = 'Stop'
$base = 'com.dtcc.intern.demo'

$javaMain = @(
    'src/main/java/com/dtcc/intern/demo/FundCompanyApplication.java'
    'src/main/java/com/dtcc/intern/demo/config/AppConfig.java'
    'src/main/java/com/dtcc/intern/demo/config/NavBootstrapProperties.java'
    'src/main/java/com/dtcc/intern/demo/config/OpenApiConfig.java'
    'src/main/java/com/dtcc/intern/demo/config/SchedulerConfig.java'
    'src/main/java/com/dtcc/intern/demo/controller/PhaseController.java'
    'src/main/java/com/dtcc/intern/demo/controller/QueryController.java'
    'src/main/java/com/dtcc/intern/demo/controller/ReconciliationController.java'
    'src/main/java/com/dtcc/intern/demo/dto/AccountFact.java'
    'src/main/java/com/dtcc/intern/demo/dto/AckPayload.java'
    'src/main/java/com/dtcc/intern/demo/dto/ConfirmationPayload.java'
    'src/main/java/com/dtcc/intern/demo/dto/ConfirmationResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/DailyPositionResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/ErrorResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/HoldingFact.java'
    'src/main/java/com/dtcc/intern/demo/dto/InboundOrderView.java'
    'src/main/java/com/dtcc/intern/demo/dto/InboxResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/NavResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/OrderFact.java'
    'src/main/java/com/dtcc/intern/demo/dto/OrderResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/OutboxResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/PageResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/PhaseResult.java'
    'src/main/java/com/dtcc/intern/demo/dto/PositionResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/PricingResult.java'
    'src/main/java/com/dtcc/intern/demo/dto/ReconResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/ReconResultPayload.java'
    'src/main/java/com/dtcc/intern/demo/dto/ReconRunResult.java'
    'src/main/java/com/dtcc/intern/demo/dto/RejectionPayload.java'
    'src/main/java/com/dtcc/intern/demo/dto/SecurityFact.java'
    'src/main/java/com/dtcc/intern/demo/dto/StatusHistoryResponse.java'
    'src/main/java/com/dtcc/intern/demo/dto/ValidationResult.java'
    'src/main/java/com/dtcc/intern/demo/entity/ConfirmedOrderExchangeChild.java'
    'src/main/java/com/dtcc/intern/demo/entity/ConfirmedOrderMaster.java'
    'src/main/java/com/dtcc/intern/demo/entity/DailyPosition.java'
    'src/main/java/com/dtcc/intern/demo/entity/DeliveryStatus.java'
    'src/main/java/com/dtcc/intern/demo/entity/DistributorAccount.java'
    'src/main/java/com/dtcc/intern/demo/entity/FundlinkPosition.java'
    'src/main/java/com/dtcc/intern/demo/entity/InboundOrderAmountChild.java'
    'src/main/java/com/dtcc/intern/demo/entity/InboundOrderExchangeChild.java'
    'src/main/java/com/dtcc/intern/demo/entity/InboundOrderMaster.java'
    'src/main/java/com/dtcc/intern/demo/entity/InboundOrderSharesChild.java'
    'src/main/java/com/dtcc/intern/demo/entity/InboxStatus.java'
    'src/main/java/com/dtcc/intern/demo/entity/MessageInbox.java'
    'src/main/java/com/dtcc/intern/demo/entity/MessageOutbox.java'
    'src/main/java/com/dtcc/intern/demo/entity/Nav.java'
    'src/main/java/com/dtcc/intern/demo/entity/OrderStatus.java'
    'src/main/java/com/dtcc/intern/demo/entity/OrderStatusHistory.java'
    'src/main/java/com/dtcc/intern/demo/entity/OrderTypeCode.java'
    'src/main/java/com/dtcc/intern/demo/entity/OutboxEventType.java'
    'src/main/java/com/dtcc/intern/demo/entity/PositionMaster.java'
    'src/main/java/com/dtcc/intern/demo/entity/ReconResult.java'
    'src/main/java/com/dtcc/intern/demo/entity/ReconStatus.java'
    'src/main/java/com/dtcc/intern/demo/entity/Security.java'
    'src/main/java/com/dtcc/intern/demo/exception/GlobalExceptionHandler.java'
    'src/main/java/com/dtcc/intern/demo/exception/PhaseBlockedException.java'
    'src/main/java/com/dtcc/intern/demo/exception/ResourceNotFoundException.java'
    'src/main/java/com/dtcc/intern/demo/exception/RuleCode.java'
    'src/main/java/com/dtcc/intern/demo/repository/ConfirmedOrderRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/Ids.java'
    'src/main/java/com/dtcc/intern/demo/repository/InboundOrderRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/MasterDataRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/MessageInboxRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/NavRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/OrderStatusHistoryRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/OutboxRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/Paging.java'
    'src/main/java/com/dtcc/intern/demo/repository/PositionRepository.java'
    'src/main/java/com/dtcc/intern/demo/repository/ReconciliationRepository.java'
    'src/main/java/com/dtcc/intern/demo/scheduler/NavScheduler.java'
    'src/main/java/com/dtcc/intern/demo/service/EndOfDayService.java'
    'src/main/java/com/dtcc/intern/demo/service/ExecutionService.java'
    'src/main/java/com/dtcc/intern/demo/service/NavService.java'
    'src/main/java/com/dtcc/intern/demo/service/OutboxService.java'
    'src/main/java/com/dtcc/intern/demo/service/PositionService.java'
    'src/main/java/com/dtcc/intern/demo/service/PricingService.java'
    'src/main/java/com/dtcc/intern/demo/service/QueryService.java'
    'src/main/java/com/dtcc/intern/demo/service/ReceiptProcessingService.java'
    'src/main/java/com/dtcc/intern/demo/service/ReceiptValidationService.java'
    'src/main/java/com/dtcc/intern/demo/service/ReconciliationService.java'
    'src/main/java/com/dtcc/intern/demo/service/RuleEngineService.java'
)

$javaTest = @(
    'src/test/java/com/dtcc/intern/demo/ApplicationWiringTest.java'
    'src/test/java/com/dtcc/intern/demo/PostgresWorkflowTest.java'
    'src/test/java/com/dtcc/intern/demo/RecordingTransactionManager.java'
    'src/test/java/com/dtcc/intern/demo/SchemaMetadataTest.java'
    'src/test/java/com/dtcc/intern/demo/entity/EntityMappingTest.java'
    'src/test/java/com/dtcc/intern/demo/controller/ControllerTest.java'
    'src/test/java/com/dtcc/intern/demo/scheduler/NavSchedulerTest.java'
    'src/test/java/com/dtcc/intern/demo/service/EndOfDayServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/ExecutionServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/NavServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/OutboxServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/PositionServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/PricingServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/QueryServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/ReceiptProcessingServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/ReceiptValidationServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/ReconciliationServiceTest.java'
    'src/test/java/com/dtcc/intern/demo/service/RuleEngineServiceTest.java'
)

$drl = @(
    'src/main/resources/rules/common-validation.drl'
    'src/main/resources/rules/exchange-validation.drl'
    'src/main/resources/rules/purchase-validation.drl'
    'src/main/resources/rules/redemption-validation.drl'
)

$created = 0
$skipped = 0

function New-SkeletonFile([string]$RelativePath, [string]$Content) {
    $full = Join-Path (Get-Location) $RelativePath
    if (Test-Path -LiteralPath $full) {
        Write-Host "SKIP    $RelativePath"
        $script:skipped++
        return
    }
    $dir = Split-Path -Parent $full
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Path $dir -Force | Out-Null }
    [System.IO.File]::WriteAllText($full, $Content, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "CREATE  $RelativePath"
    $script:created++
}

function Get-PackageOf([string]$RelativePath, [string]$Root) {
    $rel = $RelativePath.Substring($Root.Length).TrimStart('/')
    $dir = [System.IO.Path]::GetDirectoryName($rel)
    if ([string]::IsNullOrEmpty($dir)) { return '' }
    return $dir.Replace('\', '/').Replace('/', '.')
}

foreach ($f in $javaMain) {
    New-SkeletonFile $f ("package $base;`r`n" -replace [regex]::Escape($base), (Get-PackageOf $f 'src/main/java/'))
}
foreach ($f in $javaTest) {
    New-SkeletonFile $f ("package $base;`r`n" -replace [regex]::Escape($base), (Get-PackageOf $f 'src/test/java/'))
}
foreach ($f in $drl) {
    New-SkeletonFile $f "package $base.rules`r`n"
}

Write-Host ''
Write-Host "Files created: $created"
Write-Host "Files skipped (already existed): $skipped"
