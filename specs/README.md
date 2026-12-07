# `mfmarketdata` Living Specifications

This directory is the behavioral source of truth for `mfmarketdata`. Every change to business logic, REST endpoints, or RabbitMQ processors must update the corresponding spec and its tests in the same commit.

## Spec Index & Verification Matrix

| Spec | Scope | Existing Tests | Test Status / Gaps |
| :--- | :--- | :--- | :--- |
| [price-import.md](./price-import.md) | Automated EOD price import (Alpha Vantage & Polygon.io) | `MarketDataServiceTest` (`importPrices`, `importPolygonPrices`) | Partial — missing FX import, empty-response handling, batch filtering, and overwrite-protection tests |
| [manual-prices.md](./manual-prices.md) | Manual price validation, merging & MongoDB persistence | `MarketDataServiceTest` (`saveManualPrices`, `saveManualPrices4existing`), `SaveEndOfDayPriceProcessorTest` | Partial — missing `validateAndSavePrices` unknown-instrument error test & `validateSinglePriceProcessor` test |
| [instrument-sync.md](./instrument-sync.md) | Replicating approved instruments into `marketdata-db` | `SaveInstrumentProcessorTest` (`createEquity`) | Partial — missing tests for non-security types being ignored & non-`CREATE` events |
| [security-metrics-import.md](./security-metrics-import.md) | Fundamental metrics import (Alpha Vantage + UAT mock mode) & persistence | `SecurityMetricsImportTest` (6), `MockWebRequestImplTest` (2) | **Covered** — quarterly TTM (`>= 4`) incl. `netIncome`, `< 4` quarters annual fallback, `SHARES_OUTSTANDING` (`diluted`/`basic` fallback), `DIVIDENDS` latest `declaration_date`, skip on missing reports, equity filter, UAT mock mode (`lastUltimo`), MongoDB persistence |

## Spec Conventions (Tool-Agnostic Markdown)
- Each spec defines **Scope**, **Requirements (`REQ-*`)** in `Given / When / Then` form, **Contracts**, **Verification** (mapped test classes), and **Known Gaps / Open Issues**.
- Format is plain Markdown — compatible with Antigravity, OpenSpec, GitHub Spec Kit, Zed, OpenCode, or any other agent tool.
