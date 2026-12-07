# Spec: Automated EOD Price Import

## Scope
Importing end-of-day (EOD) prices from external providers (**Alpha Vantage** and **Polygon.io**) triggered asynchronously via RabbitMQ (`loadNewMarketData`) or REST (`POST /loadNewMarketData`).

## Contracts
- **Trigger (RabbitMQ):** `loadNewMarketDataProcessor-in-0` ← `loadNewMarketData`
  - `Event(START, TIME_SERIES_WEEKLY, "all" | null)` → `MarketDataService.importAllTimeSeries()`
  - `Event(START, TIME_SERIES_WEEKLY, <businesskey>)` → `MarketDataService.importTimeSeries4Instrument(key)`
  - `Event(START, PREV_CLOSE, "all" | null)` → `MarketDataService.importAllPrevClose()`
  - `Event(START, PREV_CLOSE, <businesskey>)` → `MarketDataService.importPrevClose4Instrument(key)`
- **Outbound (RabbitMQ):** `pricesupdated-out-0` → `pricesupdated` (`Event(CREATE, businesskey, EndOfDayPrices)`)

## Requirements

### REQ-IMP-01: Alpha Vantage Weekly & FX Import
- **Given** an active `EQUITY` instrument with `AdditionalMaps.EQUITYSYMBOLS` (`symbol -> currency`)
- **When** `TIME_SERIES_WEEKLY` import runs
- **Then** `AlphavantageHandler` fetches `Weekly Time Series` (`4. close`) for each symbol, maps each date to `EndOfDayPrice(value, currency)` without currency conversion, merges into existing prices, sets `lastUpdateTs`, and publishes `pricesupdated`.
- **Given** an active `CURRENCY` instrument with `AdditionalProperties.CURRENCYCODE`
- **When** `TIME_SERIES_WEEKLY` import runs
- **Then** `AlphavantageHandler` fetches `FX_DAILY` (`from_symbol=<code>&to_symbol=EUR`) and stores prices in `Instrument.DEFAULTCURRENCY`.

### REQ-IMP-02: Alpha Vantage Instrument Selection Limit
- **Given** all active instruments with `CURRENCY` type or `EQUITYSYMBOLS`
- **When** `importAllTimeSeries()` selects instruments to import
- **Then** it selects up to `20` instruments with no existing prices plus up to `20` instruments with the oldest `lastUpdateTs`.

### REQ-IMP-03: Polygon.io Previous Close Import
- **Given** an active `EQUITY` whose symbols contain **no dot (`.`)** OR an active non-`EUR` `CURRENCY`
- **When** `PREV_CLOSE` import runs
- **Then** `PolygonHandler` fetches `/v2/aggs/ticker/<symbol>/prev` (or `C:<code>EUR`), parses `results[0].c` for `LocalDate.now().minusDays(1)`, and publishes `pricesupdated`.
- **When** `importAllPrevClose()` runs for all instruments
- **Then** instruments are processed sequentially in batches of `5` with a `2-minute` delay between batches to respect rate limits.

### REQ-IMP-04: Empty Provider Response Handling
- **Given** an external provider returns no prices or an error payload
- **When** `importPrices4Instrument` runs
- **Then** a `WARN`/`ERROR` audit message is published to `logStream` and **no** `pricesupdated` event is emitted.

## Verification
- `MarketDataServiceTest#importPrices` — covers `REQ-IMP-01` (equity happy path with mocked `WebRequest`)
- `MarketDataServiceTest#importPolygonPrices` — covers `REQ-IMP-03` (single-instrument Polygon prev-close)

## Known Gaps & Open Issues
- **Spec vs. Code Discrepancy:** `README.md` states automated imports must *not* overwrite existing non-zero prices, but `MarketDataService.importPrices4Instrument` currently calls `oldPrices.putAll(newPrices)` (which overwrites matching dates). Clarify and align with a unit test before changing.
- **Missing Tests:** `CURRENCY` FX import, `REQ-IMP-02` selection ordering/limits, `REQ-IMP-04` empty/error response handling, and `LoadNewMarketDataProcessorConfig` routing.
- **Security Note:** Both `PolygonHandler` (`marketdata.polygon.api-key`) and `AlphavantageHandler` (`marketdata.alphavantage.api-key`) receive their API keys from OpenBao `apps/myfinance` (`POLYGON_API_KEY`, `ALPHAVANTAGE_API_KEY`) via `ExternalSecret` — no hardcoded API keys remain in source code.
