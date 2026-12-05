# Problem 1 - High-Precision Bond Pricing Engine

**Submission Header:** Problem 1 - High-Precision Bond Pricing Engine

**Candidate Name:** Shinjini Srivastava

**Institution & Roll Identifier:** VIT Bhopal| 23BCE10662

**GitHub Repository Link:** https://github.com/shinjini832/yubi-challenge-shinjini

**Target Commit Hash:** <paste exact 7-40 character SHA here>

## 1. Problem Definition
Fixed-income pricing demands deterministic precision across varied market conventions—frequencies, odd stubs, amortizing schedules, day-count rules, holiday calendars, ex-coupon windows, `T+n` settlement, curves, and Z-spreads—at sub-microsecond batch throughput. Evaluating fractional-exponent discounting via pure `BigDecimal` Taylor series cripples speed, whereas `Math.pow`, mutable calendars, or unordered maps break cross-platform reproducibility. Evaluators require zero hardcoding across unseen term sheets and one-command execution under 3 minutes.

## 2. Solution Approach with Use Case
Clients submit term sheets plus yields, curves, or auction bids via REST (`/api/v1/*`), Swagger UI, or the CLI `demo` profile. **Flow:** (1) `RequestSizeLimitFilter` and Bean Validation verify payloads; (2) `TermSheet`/`Bond` resolve pluggable enum-keyed strategies (`DayCountRegistry`, `BusinessDayRegistry`, `HolidayCalendarRegistry`, `CompoundingConvention`); (3) `ScheduleService` serves cached cash flows; (4) `BondFlowSupport` projects flows and `PricingService`/`YieldSolver`/`CurvePricingService` compute outputs; (5) `ElasticityService` runs isolated price-yield and OLS demand fits. **Trade-offs:** [Numeric Strategy](README.md#design-decisions) pairs `BigDecimal` cash flows/outputs (`HALF_EVEN`) with `StrictMath` `double` inner loops (`187.6x` speedup, `0.000e+00` deviation at `1e-8`); [Scope Boundaries](README.md#design-decisions) decouple `elasticity`; fixed thread pools suit CPU-bound batch pricing.

## 3. User Interface Design
Provides OpenAPI/Swagger UI (`/swagger-ui.html`), a single-page Explorer (`src/main/resources/static/index.html`) calling `/api/v1/price`, and `DemoCliRunner` (`--spring.profiles.active=demo`), which prints a 22-bond verification table, writes `/tmp/demo-output/results.json` (or `target/demo-output/results.json`), and exits `0`.

## 4. System Architecture & Technical Approach
A layered, stateless Spring Boot `3.5.16` Java 21 engine separates `domain`, `convention`, `calendar`, `schedule`, `pricing`, `curve`, `elasticity`, `cli`, and `api`. Dirty price computes $P = \sum_i CF_i \cdot DF(y,t_i)$ under periodic $(1+y/f)^{-ft}$, simple $(1+yt)^{-1}$, and continuous $e^{-yt}$ compounding; clean equals dirty minus accrued (`ACT/ACT ICMA` matches `QuantLib CashFlows::npv` unadjusted boundaries). `YieldSolver` combines bracket expansion with hybrid Newton-Raphson (analytic derivative) and bisection fallback to `1e-12` yield tolerance. `CurveBootstrapper` calibrates `MONOTONE_CUBIC_ZERO` and linear/log-linear curves with fixed-point refinement. `ScheduleService` caches `10,000` flow bundles in Caffeine via allocation-free `ScheduleCacheKey` and precomputed `ConfigurableHolidayCalendar` hashes, using `StrictMath` and `BigDecimal` (`HALF_EVEN` scale `8`).

## 5. Invariants, Concurrency & Edge Conditions
Fifteen properties (`1,000` jqwik tries each) plus unit/edge suites verify `clean+accrued==dirty`, yield round-trip (`<1e-9`), monotonicity/convexity, zero-coupon equivalence, principal conservation, zero coupon-date accrued, finite-difference duration/DV01, Z-spread zeroing, cache transparency, and order-preserving batch error isolation. `ConcurrencyAndDeterminismInvariantTest` proves bit-identical JSON across `10,000` sequential and 16-thread runs. Adversarial tests cover Feb-29/Jan-31 rolls, year-end holidays, 1-day stubs, deep-discount/negative yields, malformed inputs, and `60` independent QuantLib `1.38` out-of-sample vectors (`<=1e-8`).

## 6. Empirical Benchmarks & Performance Metrics
Intel `i5-1335U` (12 logical cores), `15.7 GiB` RAM, Windows 11, JDK `21.0.1` (`-Xms512m -Xmx2g`; 10Y semi-annual `ACT_ACT_ICMA`, 64-bond pool; [README.md](README.md#empirical-benchmarks)):

| Operation | p50 (us) | p95 (us) | p99 (us) | Throughput (ops/s ± CI) |
| --- | ---: | ---: | ---: | ---: |
| `priceSingleCached` | 2.300 | 3.000 | 5.096 | 403,306.8 ± 44,673.9 |
| `yieldSolveCached` | 38.080 | 48.448 | 90.368 | 25,207.0 ± 1,092.7 |
| `scheduleCached` / `Cold` | 0.100 | 0.100 | 0.100 | 43.9M / 322.5k (`136.1x`) |
| `batch10k` / `batch100k` | 22.2ms / 220.7ms | 27.3ms / 244.2ms | 38.5ms / 244.6ms | 43.8 / 4.2 batches/s |

12-thread throughput reached **`1,441,379 bonds/s`** (`5.95x`), 100k solver stress had **`0` failures**, JFR fixes sped 500k pricings from `4,036ms` to `1,991ms` (`2.03x`), and Docker `make run` ran `1m40.239s` cold (`0m5.598s` warm).

## 7. Trade-Off Analysis & Scalability Limits
Choosing `StrictMath` `double` loops over `BigDecimal` Taylor series trades sub-ULP precision beyond `1e-14` for `187.6x` throughput; Caffeine trades modest heap for `136.1x` lookup gain. At **10x batch scale**, bottlenecks become Jackson JSON parsing/`BigDecimal` output allocation, single-node schedule-cache memory, and CPU saturation. **Remediation:** stream NDJSON or binary Protobuf batches, expose primitive-array (`double[]`/`long[]`) schedules directly to batch loops, shard caches by term-sheet hash, and scale stateless API replicas horizontally behind a load balancer.

## 8. AI Assistance Audit Log
Built with Antigravity (Google DeepMind) and QuantLib `1.38` oracle generation (`tests/tools/`). Real AI-introduced bugs caught and fixed: (1) `Thirty360UsDayCount` ordering bug clamping Feb-28 before the 31st-day check (`feb28_to_mar31_nonleap`); (2) multiplicative vs. additive Z-spread under periodic compounding (`2.48e-4` QuantLib mismatch); (3) adjusted-boundary chaining drift on `30/360 US` (`OOS-IN_SAMPLE-06`); and (4) `ActualActualIcmaDayCount` backward-stub epoch-variable typo caught by `long_first_stub_backwards`.
