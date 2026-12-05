# Spec: Instrument Synchronization

## Scope
Replicating relevant approved instruments from `mfinstruments` into `marketdata-db` (collection `instruments`) so price and fundamental imports know which securities and currencies exist.

## Contracts
- **Inbound (RabbitMQ):** `saveInstrumentProcessor-in-0` ← `instrumentApproved` (`instruments4marketdataGroup`)

## Requirements

### REQ-INS-01: Filter Market-Data-Relevant Instrument Types
- **Given** an `instrumentApproved` (`CREATE`) event
- **When** `instrumentType` is one of `CURRENCY`, `EQUITY`, `ETF`, `BOND`, `KRYPTO`, `INDEX`, `FONDS`
- **Then** the instrument is mapped via `InstrumentMapper` and upserted (`deleteByBusinesskey` + `save`) into collection `instruments`.
- **When** `instrumentType` is any other type (e.g., `TENANT`, `GIRO`, `DEPOT`, `BUDGET`)
- **Then** the event is ignored and not stored in `marketdata-db`.

### REQ-INS-02: Ignore Non-CREATE Events
- **Given** an `instrumentApproved` event whose type is not `CREATE`
- **When** `saveInstrumentProcessor` consumes it
- **Then** a `WARN` audit message is logged and no database change is made.

## Verification
- `SaveInstrumentProcessorTest#createEquity` — covers `REQ-INS-01` (`EQUITY` persistence including `EQUITYSYMBOLS` map)

## Known Gaps
- Missing tests verifying non-market-data types (e.g., `GIRO`) are ignored, updates replace existing documents idempotently, and non-`CREATE` events are ignored.
