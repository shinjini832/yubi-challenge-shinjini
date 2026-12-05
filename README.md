# High-Precision Bond Pricing Engine

pom.xml and Makefile at the root are build files required by the Java toolchain and the one-command `make run` routine.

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

## Design Decisions

### 1. Engine Scope and Convention Boundaries (ADR-0001)

- **Core Instruments & Conventions:** Fixed-rate coupon bonds, zero-coupon bonds, bullet/amortizing principal schedules, odd short/long first and last stubs, all six ISDA/ICMA/30-360/Actual day-count rules, four business-day conventions, external JSON/CSV holiday calendars, configurable `T+n` settlement lags, and ex-coupon windows are driven strictly by enum registries and validated config records—never hardcoded bond identifiers or lookup tables.
- **Curves, Spreads & Isolated Elasticity:** Market curves support valuation-date anchoring, sorted unique pillars, zero-rate and discount-factor quotes, par bootstrapping, linear zero-rate / log-linear DF / monotone cubic zero interpolation, `FLAT` or `ERROR` extrapolation, and additive Z-spread solving. The `elasticity` package is strictly isolated from core pricing correctness paths and provides analytic price-yield elasticity plus OLS log-log empirical demand fitting with 95% confidence intervals, $R^2$, clearing-price solving, and revenue-maximizing price estimation.
- **Extensible Boundaries:** Adding a new convention requires implementing the strategy interface, registering it in its enum-keyed registry, and adding unit tests.

### 2. Hybrid Numeric Strategy (ADR-0002)

- **Decision:** Cash flows (coupon interest, scheduled principal amortization, outstanding notional) are computed in `BigDecimal` at internal scale `10` (`RoundingMode.HALF_EVEN`). Present-value discounting, analytic derivatives, duration/convexity sums, and iterative solvers (`YieldSolver`, Z-spread) execute in Java 21 `double` using `StrictMath` (`pow`, `exp`, `log`) and IEEE-754 strict semantics, converting and rounding **once** at the external boundary to `BigDecimal` scale `8` (`HALF_EVEN`).
- **Rationale & Verification:** Java `BigDecimal` lacks native fractional `pow`, `exp`, and `log`; running high-precision Taylor/CORDIC loops inside iterative solvers cuts throughput by 1–2 orders of magnitude, whereas `double` preserves ~15–17 significant digits (`ulp(100.0) ≈ 1.42e-14`), well below `1e-12` solver tolerance and the `1e-8` QuantLib agreement threshold. Across `1,000` varied bonds (`1Y–30Y`, all 6 day counts, all 3 compoundings), hybrid pricing achieved a `187.6x` speedup over pure `DECIMAL128` `BigDecimal` Taylor series with `0.000e+00` maximum clean/dirty deviation at `1e-8` output scale.

## Quick Start (One-Command Run)

Build the digest-pinned multi-stage Docker image (`maven@sha256:2fa8b351...` builder -> non-root `eclipse-temurin@sha256:c42ef675...` JRE 21 runtime) and execute the CLI demo pipeline on classpath sample data (`src/main/resources/sample/`: 22 varied bonds, 2 zero/DF curves, and the `IN-GSEC-2035-AUCTION` order book):

```bash
make run
```

Without Make:

```bash
docker build -t bond-pricing-engine:1.0.0 . && docker run --rm bond-pricing-engine:1.0.0
```

Measured Docker timings (`make run` on GitHub Codespaces):
- **Cold Docker cache (`make run`):** `1m40.239s`
- **Warm Docker cache (`make run`):** `0m5.598s`

The container prints a formatted summary table for all 22 sample bonds, verifies invariants (`0` failures), writes `/tmp/demo-output/results.json` (or `target/demo-output/results.json` locally), and exits `0`.

## Running Tests, Verification & Benchmarks

All `Makefile` Java/Maven targets (`test`, `bench`, `verify`, `clean`) execute inside the same digest-pinned JDK 21 Maven container with a persistent named Maven cache volume (`bond-engine-m2-cache`), so no host JDK or Maven installation is required:

```bash
# Run full unit, QuantLib golden, out-of-sample, concurrency, and jqwik invariant suite in Docker
make test

# Run SUBMISSION.md word-count guard (<= 800 words) + Maven Enforcer pinning + clean verify + JaCoCo checks in Docker
make verify

# Check SUBMISSION.md word count only
make wordcount

# Run JMH latencies/throughput, 1..N thread scaling, Naive BigDecimal vs Hybrid comparison, and 100k solver stats
# Writes full report to target/benchmarks/benchmarks.md
make bench

# Start the containerized REST API + Swagger UI + Explorer form on http://localhost:8080
make serve
```

On a machine with JDK 21 and Maven 3.9.x installed directly:

```bash
mvn -B clean verify
java -jar target/bond-pricing-engine-1.0.0.jar --spring.profiles.active=demo
```

Latest verified test suite (`mvn -B clean verify`): `73` tests (including `1,000`-try jqwik property invariants, `60` out-of-sample QuantLib `1.38` vectors within `1e-8`, and `16`-thread `10,000`-run JSON determinism checks), `0` failures, Maven Enforcer pinning and JaCoCo coverage thresholds (`>= 85%` bundle, `>= 92%` `convention` & `pricing`) met.

## Empirical Benchmarks

Measured on `13th Gen Intel(R) Core(TM) i5-1335U` (12 logical cores), `15.7 GiB` RAM, Windows 11 10.0 (`amd64`), Oracle JDK `21.0.1` (`-Xms512m -Xmx2g`), JMH `1.37` (`forks=1`, `warmupIterations=3 (1s)`, `measurementIterations=5 (1s)`, 99.9% CI) using a 10Y semi-annual bond (`ACT_ACT_ICMA`, `MODIFIED_FOLLOWING`, `IN_SAMPLE`, 20 flows; 10k/100k batches cycle across 64 distinct cached term sheets):

### JMH Latency Percentiles & Throughput

| Benchmark | p50 (us) | p95 (us) | p99 (us) | Mean ± 99.9% CI (us) | Throughput (ops/s ± 99.9% CI) |
| --- | ---: | ---: | ---: | ---: | ---: |
| `priceSingleCached` | 2.300 | 3.000 | 5.096 | 2.695 ± 0.110 | 403,306.8 ± 44,673.9 |
| `priceSingleViaTermSheetCached` | 2.700 | 4.096 | 13.305 | 3.516 ± 0.152 | 404,121.1 ± 25,923.7 |
| `yieldSolveCached` | 38.080 | 48.448 | 90.368 | 41.093 ± 0.440 | 25,207.0 ± 1,092.7 |
| `scheduleCached` | 0.100 | 0.100 | 0.100 | 0.072 ± 0.032 | 43,903,793.8 ± 2,989,476.9 |
| `scheduleCold` | 2.900 | 3.900 | 7.800 | 3.446 ± 0.132 | 322,499.2 ± 27,493.2 |
| `naiveBigDecimalPriceSingle` | 410.112 | 630.784 | 1205.391 | 452.809 ± 4.997 | 2,149.8 ± 479.2 |
| `batch10k` | 22216.704 | 27256.422 | 38508.954 | 22944.833 ± 790.798 | 43.8 ± 2.6 |
| `batch100k` | 220725.248 | 244187.136 | 244580.352 | 222560.256 ± 7328.103 | 4.2 ± 0.4 |

### Thread Scaling, Baselines, Solver Stress & JFR Summary

- **Baselines:** Hybrid (`double` + `StrictMath`) is **`187.6x`** faster than pure `DECIMAL128` `BigDecimal` (`403,306.8` vs `2,149.8` ops/s) with **`0.000e+00`** max clean/dirty deviation per 100 face across `1,000` varied bonds at `1e-8` scale; `Caffeine` schedule cache is **`136.1x`** faster than uncached generation (`43.9M` vs `322.5k` ops/s).
- **Thread Scaling (`Executors.newFixedThreadPool`):** `1T`: `242,284` (`1.00x`) → `2T`: `517,494` (`2.14x`) → `4T`: `734,335` (`3.03x`) → `8T`: `1,257,914` (`5.19x`) → **`12T`: `1,441,379 bonds/s` (`5.95x`)**.
- **100k Yield Solver Stress (`[-4%, +50%]`, 1Y–45Y):** `0` failures (`0.0000%`), mean `26.79` iterations (`p95 = 36`, `p99 = 38`, `max = 49`), max yield error `4.992e-13`.
- **JFR Profiling Optimizations (`ProfileWorkload`, 500k pricings):** Eliminating duplicate `StrictMath.pow` derivative evaluations (`FdLibm$Pow.compute`: `51 → 13` samples), replacing per-lookup SHA-256 hashing in `ScheduleCacheKey` (`SHA2.implCompress`: `21 → 0` samples), and caching `toEpochDay()` + boundary `yearFraction` values in `ActualActualIcmaDayCount`/`BondFlowSupport` reduced standalone elapsed time from `4,036 ms` to `1,991 ms` (**`2.03x`** speedup) and `jdk.YoungGarbageCollection` from `26` to `9`.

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

Defined in `src/main/resources/application.yml` and `src/main/resources/application-demo.yml`:

| Property | Default | Description |
| --- | --- | --- |
| `bondengine.schedule.cache-max-size` | `10000` | Maximum cached schedules in Caffeine |
| `bondengine.schedule.cache-enabled` | `true` | Enable/disable schedule caching |
| `bondengine.api.max-batch-size` | `10000` | Maximum items allowed per `POST /api/v1/price/batch` call |
| `bondengine.api.max-request-bytes` | `5242880` | Maximum HTTP JSON payload size (`5 MB`) enforced before binding |
| `bondengine.demo.sample-dir` | `classpath:sample` | Sample dataset classpath prefix or directory read under `demo` profile |
| `bondengine.demo.output-file` | `target/demo-output/results.json` | JSON report written by `DemoCliRunner` (`/tmp/demo-output/results.json` in container) |
| `management.endpoints.web.exposure.include` | `health,info` | Exposed Spring Boot Actuator endpoints |
| `springdoc.swagger-ui.path` | `/swagger-ui.html` | Swagger UI endpoint path |

## Project Structure

```text
.
├── Dockerfile                          # Digest-pinned multi-stage build (Maven 3.9.9/JDK 21 -> JRE 21 non-root)
├── Makefile                            # Dockerized Make targets (run, test, bench, serve, wordcount, verify)
├── README.md                           # Overview, architecture, design decisions, benchmarks, API & run guide
├── SUBMISSION.md                       # Concise 8-section technical summary (<= 800 words)
├── pom.xml                             # Pinned Maven build (Spring Boot 3.5.16, Enforcer, JaCoCo, JMH, jqwik)
├── src/
│   └── main/
│       ├── java/com/bondengine/        # api, calendar, cli, common, convention, curve, domain, elasticity, pricing, schedule
│       └── resources/                  # application*.yml, sample/ (22 bonds, 2 curves, bids), calendars/, static/index.html
└── tests/
    ├── java/com/bondengine/            # Unit, QuantLib golden, 15 jqwik invariants, out-of-sample, JMH benchmarks
    ├── resources/                      # golden/, application-test.yml, junit-platform.properties
    └── tools/                          # QuantLib 1.38 golden & out-of-sample fixture generators
```
