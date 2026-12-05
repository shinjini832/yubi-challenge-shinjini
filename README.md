# High-Precision Bond Pricing Engine

A deterministic, high-throughput fixed-income analytics engine built on Java 21 and Spring Boot 3.5.16 for the Yubi Engineering Campus Challenge (Problem 1). Driven entirely by pluggable strategy registries, validated domain value objects, and external configuration files rather than hardcoded instruments, the engine handles arbitrary term sheets (bullet, zero-coupon, amortizing, odd short/long stubs, ex-coupon, and `T+n` settlement), six day-count conventions (`30/360 US`, `30E/360`, `ACT/360`, `ACT/365 Fixed`, `ACT/ACT ISDA`, `ACT/ACT ICMA`), four business-day adjustment rules, external JSON/CSV holiday calendars, zero/discount-curve pricing with par bootstrapping and Z-spread solving, analytic durations/convexity/DV01, isolated price/demand elasticity analytics, and batch processing with per-item fault isolation and bit-identical determinism across runs and threads.

## Architecture

```mermaid
flowchart LR
    CLI["DemoCliRunner (--spring.profiles.active=demo)"] --> APP["Pricing & Analytics Services"]
    REST["BondPricingController (/api/v1/* + Swagger UI)"] --> VALID["Bean Validation & RequestSizeLimitFilter"]
    UI["Static Explorer (index.html)"] --> REST
    VALID --> APP

    subgraph APP["Core Engine (Stateless & Deterministic)"]
        PS["PricingService (StrictMath + BigDecimal HALF_EVEN)"]
        YS["YieldSolver (Bracketed Newton-Raphson + Bisection)"]
        CPS["CurvePricingService (CurveInterpolator & Z-Spread)"]
        CB["CurveBootstrapper (Par-to-Zero Solver)"]
        ES["ElasticityService (Isolated: Price-Yield & OLS Demand)"]
        BFS["BondFlowSupport"]
    end

    PS --> BFS
    PS --> YS
    CPS --> BFS
    CPS --> YS
    CB --> CPS

    subgraph STRAT["Strategy Registries & Bounded Cache"]
        SS["ScheduleService (Caffeine Cache + ScheduleCacheKey)"]
        DC["DayCountRegistry (6 Strategies)"]
        BDC["BusinessDayRegistry & HolidayCalendarRegistry"]
        CC["CompoundingConvention (Periodic / Simple / Continuous)"]
    end

    BFS --> SS
    BFS --> DC
    BFS --> BDC
    SS --> BDC
    PS --> CC
    CPS --> CC
```

### Request Flow

1. **Ingress & Validation:** HTTP requests pass `RequestSizeLimitFilter` (enforcing `5 MB` max payload) and Jakarta Bean Validation on DTO records (`TermSheetDto`, `PriceRequest`, `BatchPriceRequest`). In batch mode (`/api/v1/price/batch`), item validation executes per entry inside `BondPricingController` so malformed items return structured errors in place without failing valid items or altering input order.
2. **Term-Sheet & Calendar Resolution:** `DtoMapper` maps validated inputs to immutable domain records (`TermSheet`, `Bond`, `Yield`, `ZeroCurve`). `HolidayCalendarRegistry` resolves built-in calendars (`WEEKEND_ONLY`, `IN_SAMPLE`) or external `.json`/`.csv` paths into immutable `ConfigurableHolidayCalendar` instances.
3. **Cached Schedule Generation:** `ScheduleService` computes an allocation-free `ScheduleCacheKey` over `TermSheet` and `HolidayCalendar` and looks up or generates the unadjusted coupon reference boundaries and adjusted `CashFlow` schedule (`ScheduleGenerator`), supporting odd first/last stubs and amortizing notionals with `BigDecimal` internal scale `10` (`HALF_EVEN`).
4. **Pricing, Yield Solving & Risk:** `BondFlowSupport.project` slices future cash flows strictly after `settlementDate`, accumulates unadjusted ICMA reference periods (`QuantLib CashFlows::npv` semantics), computes ex-coupon-aware accrued interest, and feeds fused primitive `double[]` loops (`CompoundingConvention.evaluatePriceAndRisk` using `StrictMath` + IEEE-754 strict semantics). `YieldSolver` brackets roots across compounding domains and converges within `1e-12` via hybrid Newton-Raphson with analytic derivative and bisection fallback, rounding monetary and risk outputs once at the boundary to `BigDecimal` scale `8` (`HALF_EVEN`).
5. **Errors & Determinism:** All domain/market-data/solver/elasticity failures map through `GlobalExceptionHandler` to RFC 7807 `ProblemDetail` JSON with deterministic machine-readable `ErrorCode` values. Non-deterministic APIs (`Instant.now()`, `Math.pow`/`exp`/`log`, unseeded `Random`, `HashMap` output ordering) are disallowed across pricing paths.

## Quick Start (One-Command Run)

Build the digest-pinned multi-stage Docker image and execute the CLI demo pipeline on `data/sample/` (22 varied bonds, 2 zero/DF curves, and the `IN-GSEC-2035-AUCTION` order book):

```bash
make run
```

Measured Docker timings (`make run` on Linux/GitHub runner):
- **Cold Docker cache (`make run`):** `1m40.239s`
- **Warm Docker cache (`make run`):** `0m5.598s`

The container prints a formatted summary table for all 22 sample bonds, verifies invariants (`0` failures), writes `/app/out/results.json`, and exits `0`.

## Running Tests, Verification & Benchmarks

```bash
# Run full unit, QuantLib golden, out-of-sample, concurrency, and jqwik invariant suite
make test

# Run SUBMISSION.md word-count guard (<= 800 words) + Maven Enforcer pinning + clean verify + JaCoCo checks
make verify

# Check SUBMISSION.md word count only
make wordcount

# Run JMH latencies/throughput, 1..N thread scaling, Naive BigDecimal vs Hybrid comparison, and 100k solver stats
make bench

# Start the containerized REST API + Swagger UI + Explorer form on http://localhost:8080
make serve
```

Without Docker/Make installed locally, you can invoke the Maven Wrapper directly:

```bash
./mvnw -B clean verify
java -jar target/bond-pricing-engine-1.0.0.jar --spring.profiles.active=demo
```

Latest verified test & benchmark highlights (full details in [docs/benchmarks.md](docs/benchmarks.md)):
- **`./mvnw -B clean verify`:** `73` tests (including `1,000`-try jqwik property invariants, `60` out-of-sample QuantLib vectors within `1e-8`, and `16`-thread `10,000`-run JSON determinism checks), `0` failures, Enforcer pinning and JaCoCo coverage thresholds (`>= 85%` bundle, `>= 92%` `convention` & `pricing`) met.
- **Single bond pricing (`priceSingleCached`):** `p50 = 2.300 us`, `p99 = 5.096 us`, **`403,306.8 ops/s`** (`187.6x` faster than pure `DECIMAL128` `BigDecimal` Taylor series with `0.000e+00` deviation at `1e-8` output scale across `1,000` varied bonds).
- **12-thread batch scaling (`i5-1335U`, 12 logical cores):** **`1,441,379 bonds/s`** (`5.95x` vs. 1 thread).
- **100k yield solver stress:** `0 / 100,000` failures (`max = 49` iterations, max yield error `4.992e-13`).

## API Summary (`http://localhost:8080`)

Interactive docs & explorer UI are available when serving via `make serve`:
- Explorer UI: `http://localhost:8080/`
- Swagger UI / OpenAPI JSON: `http://localhost:8080/swagger-ui.html` · `/v3/api-docs`
- Health endpoint: `GET /actuator/health`

| Endpoint | Purpose |
| --- | --- |
| `POST /api/v1/price` | Price a bond via flat yield (`yield`) or discount/zero curve (`curve`), optionally returning the schedule |
| `POST /api/v1/price/batch` | Price up to `bondengine.api.max-batch-size` requests preserving input order and per-item errors |
| `POST /api/v1/yield` | Solve yield-to-maturity from clean price (`HYBRID` Newton-Raphson + bisection) |
| `POST /api/v1/schedule` | Generate the business-day-adjusted deterministic cash-flow schedule |
| `POST /api/v1/risk` | Compute Macaulay duration, modified duration, convexity, DV01, and price-yield elasticity |
| `POST /api/v1/curve/zspread` | Solve constant Z-spread over a zero/discount curve for an observed clean price |
| `POST /api/v1/elasticity/demand` | Estimate OLS log-log demand elasticity, 95% CI, $R^2$, and clearing price |

### `curl` Examples

**Price a bond (`POST /api/v1/price`):**

```bash
curl -sS -X POST http://localhost:8080/api/v1/price \
  -H "Content-Type: application/json" \
  -d '{
    "termSheet": {
      "instrumentId": "IN-GSEC-2035-ICMA",
      "faceValue": "1000.00",
      "currency": "INR",
      "couponRate": "0.0718",
      "issueDate": "2025-01-15",
      "maturityDate": "2035-01-15",
      "frequency": "SEMI_ANNUAL",
      "dayCount": "ACT_ACT_ICMA",
      "businessDayConvention": "MODIFIED_FOLLOWING",
      "calendarId": "IN_SAMPLE"
    },
    "settlementDate": "2025-05-15",
    "yield": { "rate": "0.0695", "compounding": "PERIODIC", "compoundingFrequency": "SEMI_ANNUAL" }
  }'
```

**Solve yield from clean price (`POST /api/v1/yield`):**

```bash
curl -sS -X POST http://localhost:8080/api/v1/yield \
  -H "Content-Type: application/json" \
  -d '{
    "termSheet": {
      "instrumentId": "US-TSY-2028",
      "faceValue": "100.00",
      "currency": "USD",
      "couponRate": "0.0450",
      "issueDate": "2025-01-15",
      "maturityDate": "2028-01-15",
      "frequency": "SEMI_ANNUAL",
      "dayCount": "ACT_ACT_ICMA",
      "businessDayConvention": "MODIFIED_FOLLOWING",
      "calendarId": "WEEKEND_ONLY"
    },
    "settlementDate": "2025-05-15",
    "cleanPrice": "99.2500"
  }'
```

**Solve Z-spread over a market curve (`POST /api/v1/curve/zspread`):**

```bash
curl -sS -X POST http://localhost:8080/api/v1/curve/zspread \
  -H "Content-Type: application/json" \
  -d '{
    "termSheet": {
      "instrumentId": "IN-GSEC-2030",
      "faceValue": "1000.00",
      "currency": "INR",
      "couponRate": "0.0725",
      "issueDate": "2025-01-15",
      "maturityDate": "2030-01-15",
      "frequency": "SEMI_ANNUAL",
      "dayCount": "THIRTY_360_US",
      "businessDayConvention": "MODIFIED_FOLLOWING",
      "calendarId": "IN_SAMPLE"
    },
    "settlementDate": "2025-04-10",
    "cleanPrice": "998.50",
    "curve": {
      "valuationDate": "2025-04-10",
      "dayCount": "ACT_365_FIXED",
      "quoteType": "ZERO_RATE",
      "compounding": "CONTINUOUS",
      "compoundingFrequency": "ANNUAL",
      "interpolation": "LINEAR_ZERO_RATE",
      "extrapolation": "FLAT",
      "pillars": [
        { "tenorYears": "0.50", "value": "0.0650" },
        { "tenorYears": "2.00", "value": "0.0680" },
        { "tenorYears": "5.00", "value": "0.0705" }
      ]
    }
  }'
```

**Demand curve elasticity & clearing price (`POST /api/v1/elasticity/demand`):**

```bash
curl -sS -X POST http://localhost:8080/api/v1/elasticity/demand \
  -H "Content-Type: application/json" \
  -d '{
    "targetQuantity": "4500.00",
    "bids": [
      { "price": "99.00", "quantity": "6150.00" },
      { "price": "100.00", "quantity": "5050.00" },
      { "price": "101.00", "quantity": "4140.00" },
      { "price": "102.00", "quantity": "3410.00" }
    ]
  }'
```

## Configuration Reference

Defined in `src/main/resources/application.yml` and `application-demo.yml`:

| Property | Default | Description |
| --- | --- | --- |
| `bondengine.schedule.cache-max-size` | `10000` | Maximum cached schedules in Caffeine |
| `bondengine.schedule.cache-enabled` | `true` | Enable/disable schedule caching |
| `bondengine.api.max-batch-size` | `10000` | Maximum items allowed per `POST /api/v1/price/batch` call |
| `bondengine.api.max-request-bytes` | `5242880` | Maximum HTTP JSON payload size (`5 MB`) enforced before binding |
| `bondengine.demo.sample-dir` | `data/sample` | Input directory read under `--spring.profiles.active=demo` |
| `bondengine.demo.output-file` | `out/results.json` | JSON report written by `DemoCliRunner` |
| `management.endpoints.web.exposure.include` | `health,info` | Exposed Spring Boot Actuator endpoints |
| `springdoc.swagger-ui.path` | `/swagger-ui.html` | Swagger UI endpoint path |

## Project Structure

```text
.
├── Dockerfile                          # Digest-pinned multi-stage build (Maven 3.9.9/JDK 21 -> JRE 21 non-root)
├── Makefile                            # One-command run, test, bench, serve, wordcount, verify targets
├── README.md                           # Project overview, architecture, API, and run guide
├── SUBMISSION.md                       # Concise 8-section technical summary (<= 800 words)
├── pom.xml                             # Pinned Maven build (Spring Boot 3.5.16, Enforcer, JaCoCo, JMH, jqwik)
├── mvnw / mvnw.cmd / .mvn/             # Pinned Maven Wrapper 3.3.2 (Maven 3.9.9)
├── data/sample/                        # 22 sample bonds, 2 curves, and auction demand bids
├── docs/
│   ├── adr/                            # Architectural Decision Records (0001-scope, 0002-numeric-strategy)
│   ├── ai-log-notes.md                 # Genuine AI debugging & fix audit trail
│   └── benchmarks.md                   # Empirical JMH, scaling, baseline deviation, 100k solver & JFR report
├── tools/                              # QuantLib 1.38 golden & out-of-sample fixture generators
├── src/main/
│   ├── java/com/bondengine/            # api, calendar, cli, common, convention, curve, domain, elasticity, pricing, schedule
│   └── resources/                      # application*.yml, bundled calendars (JSON/CSV), static index.html
└── tests/
    ├── java/com/bondengine/            # Unit, QuantLib golden, 15 jqwik invariants, out-of-sample, JMH benchmarks
    └── resources/golden/               # QuantLib reference vectors & test config
```
