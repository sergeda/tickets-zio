# Tickets4Sale

A ticket inventory service for theater shows, built with Scala 3 and ZIO. It loads show data from a CSV file at startup, holds it in memory, and exposes REST endpoints to query available shows by date and to order tickets with genre-based pricing, time-based discounts, and overbooking protection.

## Design Considerations

### Functional Architecture with ZIO

The application is built entirely on the ZIO effect system. All side effects (file I/O, HTTP serving, configuration loading) are expressed as ZIO effects, keeping business logic pure and composable. Dependency injection is handled through ZIO layers.

### In-Memory, Precomputed Data

Show data is loaded from CSV and fully prepared at startup: final performance dates, discount dates, and discounted prices are all precomputed into `PreparedShow` records stored in an immutable `Map` keyed by genre. This means query-time work is limited to date filtering and JSON serialization — no config lookups or price calculations happen per request.

### Atomic Ticket Sales

Sold ticket counts are tracked in a ZIO `TMap` (Software Transactional Memory) keyed by (show title, performance date). Orders run inside an STM transaction that atomically reads the current count, checks availability, and updates — ensuring no overbooking under concurrent access.

### Fail-Fast Configuration Validation

`AppConfig` validates all settings at startup (e.g. `ticketsPerDay > 0`, `discountStartDay` within `showRunDays` range, `discountPercent` between 0–100). Genre names in the CSV are also validated against the configured genres. If anything is wrong, the application fails immediately with a descriptive error rather than serving incorrect data.

### Price Precision

All prices are represented as `BigDecimal` throughout the domain — from configuration through to API responses — to avoid floating-point rounding errors in discount calculations.

### Layered Separation of Concerns

The codebase is organized into distinct layers:

- **Models** (`models/`) — Domain types: `Show`, `PreparedShow`, `ShowEntry`, `GenreGroup`, `InventoryResponse`, `OrderRequest`, `OrderSuccess`, `OrderFailure`
- **Service** (`InventoryService`) — Core business logic: CSV loading, show preparation, date-filtered inventory queries, ticket ordering with overbooking protection
- **Handler** (`handlers/`) — Bridges HTTP requests to service calls, handles date parsing and error responses
- **Routes** (`routes/`) — HTTP routing definitions using zio-http's `Routes` DSL
- **Codecs** (`codecs/`) — JSON encoder derivations via zio-json
- **Config** (`AppConfig`) — Typed configuration with validation

### Error Handling

Errors are modeled as sealed traits (`ConfigError`, `InventoryError`) with descriptive messages, propagated through ZIO's typed error channel. Invalid API input (e.g. malformed dates) returns HTTP 400 with an error message.

## Configuration

All settings are in `src/main/resources/application.conf`:

```hocon
genres = [
  { genre = "Musicals", price = 70 }
  { genre = "Comedy",   price = 50 }
  { genre = "Drama",    price = 40 }
]

discountStartDay = 81      # Day of the run when discounts begin
discountPercent  = 20       # Discount percentage
showRunDays      = 100      # How many days each show runs
inventoryFile    = "shows.csv"
ticketsPerDay    = 100      # Theater capacity (seats per show per day)
```

## Show Data

Before running the application, you must provide a CSV file with show data. By default the application looks for `shows.csv` in the project root (configurable via `inventoryFile` in `application.conf`).

The file must have a header row and three columns — title, opening date (`YYYY-MM-DD`), and a genre matching one of the configured genres:

```csv
Title,Opening day,Genre
The Phantom of the Opera,2026-01-01,Musicals
Hamilton,2026-02-01,Musicals
The Play That Goes Wrong,2026-03-01,Comedy
1984,2026-01-10,Drama
```

## Running the Application

```bash
sbt run
```

This starts an HTTP server on the default port (8080).

### Query inventory

Query available shows for a given date:

```bash
curl http://localhost:8080/inventory/2026-02-15
```

Example response:

```json
{
  "inventory": [
    {
      "genre": "Musicals",
      "shows": [
        { "title": "The Phantom of the Opera", "tickets_available": 100, "price": 56.0 },
        { "title": "Hamilton", "tickets_available": 100, "price": 70 }
      ]
    },
    {
      "genre": "Drama",
      "shows": [
        { "title": "1984", "tickets_available": 100, "price": 40 }
      ]
    }
  ]
}
```

Shows only appear if the query date falls within their run period (opening day through opening day + `showRunDays`). Prices reflect the base genre price, or the discounted price if the show has been running for `discountStartDay` or more days. Requests for past dates (strictly before today) are rejected with HTTP 400.

### Order tickets

Purchase tickets for a specific show and performance date:

```bash
curl -X POST http://localhost:8080/inventory/order \
  -H "Content-Type: application/json" \
  -d '{"show": "Cats", "performance_date": "2026-02-15", "tickets": 10}'
```

Successful response:

```json
{
  "status": "success",
  "show": "Cats",
  "performance_date": "2026-02-15",
  "tickets_bought": 10,
  "tickets_available": 90
}
```

Failed response (insufficient tickets):

```json
{
  "status": "failure",
  "show": "Cats",
  "performance_date": "2026-02-15",
  "message": "Ordered 10 tickets, but only 9 are available"
}
```

Orders are all-or-nothing: if the requested number exceeds availability, no tickets are sold. The inventory endpoint reflects updated availability after successful orders. Overbooking is impossible — concurrent orders are handled atomically per show/date.

## Running Tests

```bash
sbt test
```

Tests cover configuration validation, CSV parsing, date filtering, pricing logic, ticket ordering (including concurrency), and HTTP endpoint behavior using ZIO Test.
