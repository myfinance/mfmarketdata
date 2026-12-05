# Spec: Manual Price Validation & Persistence

## Scope
Validating manually submitted EOD prices, merging them with existing price history, and persisting approved prices to MongoDB (`marketdata-db`, collection `prices`).

## Contracts
- **REST Endpoints (`MarketDataApiImpl`):**
  - `GET /endOfDayPrices?businesskey=<key>` → returns stored `EndOfDayPrices` from MongoDB.
  - `POST /mf/validatePrices` → publishes `Event(CREATE, businesskey, EndOfDayPrices)` to `validateSinglePriceRequest-out-0`.
- **Inbound (RabbitMQ):**
  - `validateSinglePriceProcessor-in-0` ← `validateSinglePriceRequest` (`CREATE` only)
  - `saveEndOfDayPriceProcessor-in-0` ← `pricesupdated` (`CREATE` only)
- **Outbound (RabbitMQ):**
  - `pricesupdated-out-0` → `pricesupdated`
  - `mflog-out-0` → `logStream` (`AuditType.PRICECHANGEDEVENT` on save)

## Requirements

### REQ-PRC-01: Instrument Existence Validation
- **Given** a `validateSinglePriceRequest` (`CREATE`) event for `instrumentBusinesskey`
- **When** `MarketDataService.validateAndSavePrices` runs
- **Then** it verifies the instrument exists in `instruments`; if absent, it fails with `MFMsgKey.UNKNOWN_INSTRUMENT_EXCEPTION` via `AuditService` and emits no `pricesupdated` event.

### REQ-PRC-02: Price Merging & Manual Override
- **Given** existing stored `EndOfDayPrices` for an instrument (or none yet)
- **When** `MarketDataService.savePrices` runs with new date-to-price entries
- **Then** all existing dates are preserved, new dates are added, matching dates are updated (manual override), and the merged `EndOfDayPrices` is emitted to `pricesupdated`.

### REQ-PRC-03: Idempotent Price Persistence
- **Given** a `pricesupdated` (`CREATE`) event
- **When** `saveEndOfDayPriceProcessor` consumes it
- **Then** any previous document for `instrumentBusinesskey` is replaced (`deleteByInstrumentBusinesskey` + `save`) in collection `prices`, and an audit log with `AuditType.PRICECHANGEDEVENT` is emitted.
- **Given** a non-`CREATE` event type
- **When** consumed by either processor
- **Then** a `WARN` audit message is logged and no database write occurs.

## Verification
- `MarketDataServiceTest#saveManualPrices` — covers `REQ-PRC-02` (new instrument price map)
- `MarketDataServiceTest#saveManualPrices4existing` — covers `REQ-PRC-02` + `REQ-PRC-03` (merging into persisted prices)
- `SaveEndOfDayPriceProcessorTest#saveEquityPrices` — covers `REQ-PRC-03` (persistence in Testcontainers MongoDB)

## Known Gaps
- Missing tests for `REQ-PRC-01` (unknown instrument error path and `validateSinglePriceProcessor` consumer) and non-`CREATE` event handling.
