# Spec: Security Metrics (Fundamentals) Import

## Scope
Raw fundamental data import for equities from Alpha Vantage (`OVERVIEW`, `CASH_FLOW`, `INCOME_STATEMENT`, `BALANCE_SHEET`), resolving `currencyCode` → `currencyKey`, and emitting `securitymetricsupdated` for downstream processing.

> **Service Boundary:** `mfmarketdata` is a pure raw importer. Comparing `fiscalEndDate` against previously stored metrics (skip if equal/older, reset if currency changed, merge missing fields if newer & same currency) is owned by `mfsecuritymetrics`.

## Contracts
- **Trigger (RabbitMQ):** `loadNewMarketDataProcessor-in-0` ← `loadNewMarketData`
  - `Event(START, SECURITYMETRICS, "all" | null)` → `MarketDataService.importSecurityMetrics()`
  - `Event(START, SECURITYMETRICS, <businesskey>)` → `MarketDataService.importSecurityMetrics4InstrumentKey(key)`
- **Outbound (RabbitMQ):** `securitymetricsupdated-out-0` → `securitymetricsupdated` (`Event(CREATE, businesskey, SecurityMetrics)`)
- **Inbound Persistence (RabbitMQ):** `saveSecurityMetricsProcessor-in-0` ← `securitymetricsupdated` (`saveSecuritymetricsGroup`) → upserts document in collection `SecurityMetrics` (used to track `lastUpdateTs` for import scheduling).

## Requirements

### REQ-MET-01: Eligible Equity Filtering
- **Given** active instruments in `marketdata-db`
- **When** `importSecurityMetrics()` runs
- **Then** only instruments with `EQUITYSYMBOLS` and `SOURCEOFSECURITYMETRICS` equal to `"ALPHAVANTAGE"` or `"all"` are considered, selecting up to `5` unimported plus up to `5` oldest-updated instruments.

### REQ-MET-02: Quarterly vs. Annual Report Selection & TTM Aggregation
- **Given** Alpha Vantage `CASH_FLOW`, `INCOME_STATEMENT`, and `BALANCE_SHEET` responses for an equity
- **When** `newestQuarterlyDate` is after `newestAnnualDate` **and** at least **4 quarterly reports** are available
- **Then**:
  - `fiscalEndDate` is set to `newestQuarterlyDate` (using the quarterly report matching `newestQuarterlyDate`).
  - The 7 flow metrics are summed across the latest 4 quarterly reports (TTM):
    - Cash Flow: `operatingCashflow`, `capitalExpenditures`
    - Income Statement: `revenue` (`totalRevenue`), `ebit`, `ebitda`, `grossProfit`, `operatingIncome`
  - Balance Sheet point-in-time metrics (`totalAssets`, `totalLiabilities`, `shortLongTermDebtTotal`, `totalCash`, `goodwill`, `totalEquity`, `currentLiabilities`) are taken from the latest quarterly report (`newestQuarterlyDate`).
- **When** `newestQuarterlyDate` is not after `newestAnnualDate`, **or** fewer than 4 quarterly reports are available
- **Then** the latest **annual report** (`newestAnnualDate`) is used for all flow and balance-sheet fields and `fiscalEndDate`.
- **When** neither `>= 4` quarterly reports nor any annual report is available (resulting in no `fiscalEndDate`)
- **Then** the instrument is **skipped** and **no** `securitymetricsupdated` event is emitted.

### REQ-MET-03: Overview, Historical Maps & Currency Resolution
- **Given** a valid imported `SecurityMetrics` with `fiscalEndDate` and `currencyCode`
- **When** `MarketDataService` completes the import
- **Then**:
  - `OVERVIEW` populates `currencyCode`, `sector`, `country`, `dividendPerShare`, `eps`, `sharesOutstanding`, `beta`.
  - Annual reports populate `historicalFreeCashflow`, `historicalRevenue`, `historicalNetIncome`, `operatingIncomeLastYear`, and `hasDividendsOrBuyBacks`.
  - `currencyCode` is resolved to a `CURRENCY` instrument's `currencyKey` (failing with `MFMsgKey.UNKNOWN_INSTRUMENT_EXCEPTION` if missing).
  - `lastUpdateTs` is set and `securitymetricsupdated` (`CREATE`) is emitted.

## Verification
- `SecurityMetricsImportTest` — covers `REQ-MET-01`, `REQ-MET-02` (quarterly TTM, `< 4` quarters annual fallback, annual-newest, skip when no reports), `REQ-MET-03` (overview + historical maps + currency resolution), and `saveSecurityMetricsProcessor` persistence.

## Known Gaps & Open Issues
- **Unimplemented Provider:** `PolygonHandler.importSecurityMetrics` currently throws `UnsupportedOperationException`.
- **Unused Processor:** `LoadSecurityMetricsProcessorConfig` exists in `events/in` but is not registered in `spring.cloud.function.definition`.
- **Downstream Spec Pending:** `mfsecuritymetrics` needs its companion spec & fixes for: skip when `new.fiscalEndDate <= existing.fiscalEndDate`, full reset when `new.fiscalEndDate > existing.fiscalEndDate && currency differs`, and merge missing fields when `new.fiscalEndDate > existing.fiscalEndDate && currency matches`.
