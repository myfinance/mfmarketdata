# Spec: Security Metrics (Fundamentals) Import

## Scope
Importing fundamental financial data for equities from Alpha Vantage (`OVERVIEW`, `CASH_FLOW`, `INCOME_STATEMENT`, `BALANCE_SHEET`), resolving currency keys, and storing/emitting `SecurityMetrics` for `mfsecuritymetrics`.

## Contracts
- **Trigger (RabbitMQ):** `loadNewMarketDataProcessor-in-0` ← `loadNewMarketData`
  - `Event(START, SECURITYMETRICS, "all" | null)` → `MarketDataService.importSecurityMetrics()`
  - `Event(START, SECURITYMETRICS, <businesskey>)` → `MarketDataService.importSecurityMetrics4InstrumentKey(key)`
- **Outbound (RabbitMQ):** `securitymetricsupdated-out-0` → `securitymetricsupdated` (`Event(CREATE, businesskey, SecurityMetrics)`)
- **Inbound Persistence (RabbitMQ):** `saveSecurityMetricsProcessor-in-0` ← `securitymetricsupdated` (`saveSecuritymetricsGroup`) → replaces document in collection `SecurityMetrics`.

## Requirements

### REQ-MET-01: Eligible Equity Filtering
- **Given** active instruments in `marketdata-db`
- **When** `importSecurityMetrics()` runs
- **Then** only instruments with `EQUITYSYMBOLS` and `SOURCEOFSECURITYMETRICS` equal to `"ALPHAVANTAGE"` or `"all"` are considered, selecting up to `5` unimported plus up to `5` oldest-updated instruments.

### REQ-MET-02: Multi-Endpoint Fundamental Aggregation
- **Given** an `EQUITY` instrument with at least one equity symbol
- **When** `AlphavantageHandler.importSecurityMetrics` runs
- **Then** it fetches `OVERVIEW`, `CASH_FLOW`, `INCOME_STATEMENT`, and `BALANCE_SHEET` (retrying up to `3` times with a `5s` pause between requests) and populates TTM/latest figures, historical revenue/net income/FCF maps, and `hasDividendsOrBuyBacks`.

### REQ-MET-03: Currency Key Resolution & Approval
- **Given** imported `SecurityMetrics` with a `currencyCode`
- **When** `MarketDataService` resolves the currency
- **Then** it looks up the matching `CURRENCY` instrument to set `currencyKey` (failing with `MFMsgKey.UNKNOWN_INSTRUMENT_EXCEPTION` if missing), sets `lastUpdateTs`, and emits `securitymetricsupdated`.

## Verification
- *(No automated tests exist yet.)*

## Known Gaps & Bugs Identified
- **Potential Bug in `AlphavantageHandler` (lines 253, 323, 419):** When `newestQuarterlyDate.isAfter(newestAnnualDate)`, the code filters `quarterlyReports` by `equals(newestAnnualDate)` instead of `newestQuarterlyDate` and calls `.get()` without checking `isPresent()`.
- **Unimplemented Provider:** `PolygonHandler.importSecurityMetrics` currently throws `UnsupportedOperationException`.
- **Unused Processor:** `LoadSecurityMetricsProcessorConfig` exists in `events/in` but is not registered in `spring.cloud.function.definition`.
- **Test Gap:** Add mocked-`WebRequest` tests covering `REQ-MET-01`..`03` before refactoring.
