# `mfmarketdata` — Agent Guide

## Overview
Reactive Java 17 / Spring Boot 3.1.4 microservice (`port: 30033`, MongoDB: `marketdata-db`) responsible for importing, validating, and storing end-of-day (EOD) prices and fundamental security data from external providers (Alpha Vantage, Polygon.io). Parent POM: `de.hf.myfinance:root`.

## Domain Invariants (from `README.md`)
- Automated imports **never overwrite** an existing non-zero price; only manual overrides may replace existing prices.
- Prices are stored without currency conversion.

## Key Structure (`src/main/java/de/hf/myfinance/marketdata/`)
- `api/MarketDataApiImpl.java` — Implements `de.hf.myfinance.restapi.MarketDataApi`.
- `service/MarketDataService.java` — Core price/import orchestration.
- `importhandler/` — `ImportHandler`, `AlphavantageHandler`, `PolygonHandler`.
- `webtools/` — `WebRequest`, `WebRequestImpl`.
- `persistence/` — `DataReader`, MapStruct mappers, repositories, and MongoDB entities:
  - `EndOfDayPricesEntity` (`prices`), `InstrumentEntity` (`instruments`), `SecurityMetricsEntity` (`SecurityMetrics`).
- `events/in/` & `events/out/` — Spring Cloud Stream processors and producers.

## Interfaces & Contracts
- **REST Endpoints**: `GET /`, `POST /loadNewMarketData`, `GET /endOfDayPrices?businesskey=...`, `POST /mf/validatePrices`.
- **RabbitMQ Inbound (`src/main/resources/application.yaml`)**:
  - `saveInstrumentProcessor-in-0` ← `instrumentApproved`
  - `loadNewMarketDataProcessor-in-0` ← `loadNewMarketData` (triggered by `mfcomposite` / `mfshell`)
  - `saveEndOfDayPriceProcessor-in-0` ← `pricesupdated`
  - `validateSinglePriceProcessor-in-0` ← `validateSinglePriceRequest`
  - `saveSecurityMetricsProcessor-in-0` ← `securitymetricsupdated`
- **RabbitMQ Outbound**:
  - `pricesupdated-out-0` → `pricesupdated` (consumed by self, `mfvaluation`, `mfsecuritymetrics`)
  - `securitymetricsupdated-out-0` → `securitymetricsupdated` (consumed by self, `mfsecuritymetrics`)
  - `loadNewMarketData-out-0` → `loadNewMarketData`
  - `validateSinglePriceRequest-out-0` → `validateSinglePriceRequest`
  - `mflog-out-0` → `logStream`

## Build & Test
- **Tests**: 8 test files (14 tests) in `src/test/java/de/hf/myfinance/marketdata/` (JUnit 5, `@SpringBootTest`, Mockito, Testcontainers MongoDB via `MongoDbTestBase`, Spring Cloud Stream Test Binder, `WebRequestTestImpl` stub, `MockWebRequestImplTest`). Requires Docker/OrbStack running.
- **Commands**:
  - Test: `mvn clean test` (uses default `~/.m2/settings.xml`; avoid repo `settings.xml` which references legacy `.73` Nexus IP; add `-Djacoco=true` for coverage)
  - Image: `jib-maven-plugin` → `holgerfischer/myfinance-mfmarketdata:${project.version}`

## Specs & Maintenance
- **Living Specifications:** See [specs/README.md](./specs/README.md) for the behavioral contract and test coverage matrix:
  - [specs/price-import.md](./specs/price-import.md) — Alpha Vantage & Polygon EOD price import
  - [specs/manual-prices.md](./specs/manual-prices.md) — Manual price validation, merge & persistence
  - [specs/instrument-sync.md](./specs/instrument-sync.md) — Instrument replication filter
  - [specs/security-metrics-import.md](./specs/security-metrics-import.md) — Fundamental metrics import
- Follow the `spec-driven-change` workflow: read and update the relevant `specs/*.md` file and its tests alongside any code change, and keep this `AGENTS.md` up to date.
