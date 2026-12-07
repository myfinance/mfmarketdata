# Spec: Security Metrics (Fundamentals) Import

## Scope
Raw fundamental data import for equities from Alpha Vantage (`SHARES_OUTSTANDING`, `DIVIDENDS`, `CASH_FLOW`, `INCOME_STATEMENT`, `BALANCE_SHEET`), resolving `currencyCode` → `currencyKey`, and emitting `securitymetricsupdated` for downstream processing.

> **Service Boundary:** `mfmarketdata` is a pure raw importer — no derived metrics (such as `eps`) are calculated here. Comparing `fiscalEndDate` against previously stored metrics (skip if equal/older, reset on newer/currency change) and calculating derived ratios (`eps = netIncome / sharesOutstanding`, P/E, ROA, ROE, etc.) are owned by `mfsecuritymetrics`.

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
  - The 8 flow metrics are summed across the latest 4 quarterly reports (TTM):
    - Cash Flow: `operatingCashflow`, `capitalExpenditures`
    - Income Statement: `revenue` (`totalRevenue`), `ebit`, `ebitda`, `grossProfit`, `operatingIncome`, `netIncome`
  - Balance Sheet point-in-time metrics (`totalAssets`, `totalLiabilities`, `shortLongTermDebtTotal`, `totalCash`, `goodwill`, `totalEquity`, `currentLiabilities`) are taken from the latest quarterly report (`newestQuarterlyDate`).
- **When** `newestQuarterlyDate` is not after `newestAnnualDate`, **or** fewer than 4 quarterly reports are available
- **Then** the latest **annual report** (`newestAnnualDate`) is used for all flow and balance-sheet fields and `fiscalEndDate`.
- **When** neither `>= 4` quarterly reports nor any annual report is available (resulting in no `fiscalEndDate`)
- **Then** the instrument is **skipped** and **no** `securitymetricsupdated` event is emitted.

### REQ-MET-03: Shares Outstanding, Dividends, Historical Maps & Currency Resolution
- **Given** Alpha Vantage `SHARES_OUTSTANDING`, `DIVIDENDS`, and financial statement responses for an equity
- **When** `MarketDataService` completes the import
- **Then**:
  - `SHARES_OUTSTANDING` selects the entry in `data` with the latest valid `date` and sets `sharesOutstanding` from `shares_outstanding_diluted` (falling back to `shares_outstanding_basic` if diluted is missing or `"None"`).
  - `DIVIDENDS` selects the entry in `data` with the latest valid `declaration_date` and sets `dividendPerShare` from `amount` (defaulting to `0.0` if `data` is empty or has no valid `declaration_date`).
  - `OVERVIEW` is not called (`sector`, `country`, `beta`, and `eps` are not populated by `mfmarketdata`).
  - Annual reports populate `historicalFreeCashflow`, `historicalRevenue`, `historicalNetIncome`, `operatingIncomeLastYear`, and `hasDividendsOrBuyBacks`.
  - `currencyCode` (from `reportedCurrency`) is resolved to a `CURRENCY` instrument's `currencyKey` (failing with `MFMsgKey.UNKNOWN_INSTRUMENT_EXCEPTION` if missing).
  - `lastUpdateTs` is set and `securitymetricsupdated` (`CREATE`) is emitted.

### REQ-MET-04: UAT Mock Provider Mode (`marketdata.mock.enabled=true`)
- **Given** `marketdata.mock.enabled=true` (used in `mftest` on Cluster A where live Alpha Vantage access is unavailable)
- **When** `MockWebRequestImpl` replaces `WebRequestImpl`
- **Then**:
  - Any requested symbol receives valid, randomized Alpha Vantage payloads (`SHARES_OUTSTANDING`, `DIVIDENDS`, `CASH_FLOW`, `INCOME_STATEMENT`, `BALANCE_SHEET`, `TIME_SERIES_WEEKLY`, `FX_DAILY`) and Polygon `prev` payloads.
  - Quarterly reports contain 4 consecutive quarter-ends ending on the **last quarter-end (`03-31`, `06-30`, `09-30`, or `12-31`) that is `<= LocalDate.now()`**, so `fiscalEndDate` always resolves to the last non-future quarter ultimo.
  - Annual reports contain 5 prior `12-31` fiscal years so historical FCF/revenue/net-income maps populate cleanly.
  - Retry delay is configurable via `marketdata.alphavantage.retry-delay-ms` (default `5000`, set to `0` in mock mode).

## Verification
- `SecurityMetricsImportTest` (6 tests) — covers `REQ-MET-01`, `REQ-MET-02` (quarterly TTM including `netIncome`, `< 4` quarters annual fallback, skip when no reports), `REQ-MET-03` (`SHARES_OUTSTANDING` latest date + `diluted`/`basic` fallback, `DIVIDENDS` latest `declaration_date` + empty fallback, historical maps, currency resolution), and `saveSecurityMetricsProcessor` persistence.
- `MockWebRequestImplTest` (2 tests) — covers `REQ-MET-04` (last-ultimo boundary dates across all 4 quarters + full `AlphavantageHandler.importSecurityMetrics` integration with `MockWebRequestImpl`).

## Known Gaps & Open Issues
- **Unimplemented Provider:** `PolygonHandler.importSecurityMetrics` currently throws `UnsupportedOperationException`.
- **Unused Processor:** `LoadSecurityMetricsProcessorConfig` exists in `events/in` but is not registered in `spring.cloud.function.definition`.
- **Downstream Spec:** See `../mfsecuritymetrics/specs/security-metrics-validation.md` for date gating (`<= existing` skip), full reset on currency change, and field preservation on newer same-currency reports.
