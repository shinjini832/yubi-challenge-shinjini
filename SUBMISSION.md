# Problem 1 - High-Precision Bond Pricing Engine

**Submission Header:** Problem 1 - High-Precision Bond Pricing Engine

**Candidate Name:** Shinjini Srivastava

**Institution & Roll Identifier:** VIT Bhopal| 23BCE10662

**GitHub Repository Link:** https://github.com/shinjini832/yubi-challenge-shinjini

**Target Commit Hash:** <paste exact 7-40 character SHA here>

## 1. Problem Definition
Fixed-income pricing demands deterministic precision across varied market conventions—frequencies, odd stubs, amortizing schedules, day-count rules, holiday calendars, ex-coupon windows, `T+n` settlement, curves, and Z-spreads—at sub-microsecond batch throughput. Evaluating fractional-exponent discounting via pure `BigDecimal` Taylor series cripples speed, whereas `Math.pow`, mutable calendars, or unordered maps break cross-platform reproducibility. Evaluators require zero hardcoding across unseen term sheets and one-command execution under 3 minutes.

## 2. Solution Approach with Use Case
Users submit term sheets, yields, curves, or bids via REST (`/api/v1/*`), Swagger UI, or CLI `demo`. **Flow:** (1) `RequestSizeLimitFilter` and Bean Validation validate requests; (2) `TermSheet`/`Bond` resolve enum registries (`DayCountRegistry`, `BusinessDayRegistry`, `HolidayCalendarRegistry`, `CompoundingConvention`); (3) `ScheduleService` serves cached schedules; (4) `BondFlowSupport`, `PricingService`, `YieldSolver`, and `CurvePricingService` price flows; (5) `ElasticityService` fits isolated price-yield/demand elasticity. **Trade-offs:** [Numeric Strategy](README.md#design-decisions) pairs `BigDecimal` cash flows/outputs (`HALF_EVEN`) with `StrictMath` `double` inner loops (`187.6x` speedup, `0.000e+00` deviation at `1e-8`); [Scope Boundaries](README.md#design-decisions) decouple `elasticity`; fixed pools fit CPU-bound batches.

## 3. User Interface Design
Provides OpenAPI/Swagger UI (`/swagger-ui.html`), a single-page Explorer (`src/main/resources/static/index.html`) calling `/api/v1/price`, and `DemoCliRunner` (`--spring.profiles.active=demo`), which prints a 22-bond verification table, writes `/tmp/demo-output/results.json` (or `target/demo-output/results.json`), and exits `0`.

## 4. System Architecture & Technical Approach
Layered stateless Spring Boot `3.5.16` / Java 21 separates `domain`, `convention`, `calendar`, `schedule`, `pricing`, `curve`, `elasticity`, `cli`, and `api`. Dirty price computes $P = \sum_i CF_i \cdot DF(y,t_i)$ under periodic $(1+y/f)^{-ft}$, simple $(1+yt)^{-1}$, and continuous $e^{-yt}$ compounding; clean equals dirty minus accrued (`ACT/ACT ICMA` matches `QuantLib CashFlows::npv` unadjusted boundaries). `YieldSolver` pairs bracket expansion with hybrid Newton-Raphson (analytic derivative) and bisection to `1e-12` tolerance. `CurveBootstrapper` calibrates `MONOTONE_CUBIC_ZERO` and linear/log-linear curves with fixed-point refinement. `ScheduleService` caches `10,000` bundles via Caffeine, `ScheduleCacheKey`, and precomputed `ConfigurableHolidayCalendar` hashes, using `StrictMath` and `BigDecimal` (`HALF_EVEN` scale `8`).

## 5. Invariants, Concurrency & Edge Conditions
Fifteen properties (`1,000` jqwik tries each) plus unit/edge suites verify `clean+accrued==dirty`, yield round-trip (`<1e-9`), monotonicity/convexity, zero-coupon equivalence, principal conservation, zero coupon-date accrued, finite-difference duration/DV01, Z-spread zeroing, cache transparency, and order-preserving batch error isolation. `ConcurrencyAndDeterminismInvariantTest` proves bit-identical JSON across `10,000` sequential and 16-thread runs. Adversarial cases test Feb-29/Jan-31 rolls, year-end holidays, 1-day stubs, deep-discount/negative yields, malformed inputs, and `60` QuantLib `1.38` out-of-sample vectors (`<=1e-8`).

## 6. Empirical Benchmarks & Performance Metrics
Intel `i5-1335U` (12 logical cores), `15.7 GiB` RAM, Windows 11, JDK `21.0.1` (`-Xms512m -Xmx2g`; 10Y semi-annual `ACT_ACT_ICMA`, 64-bond pool; [README.md](README.md#empirical-benchmarks)):

| Operation | p50 (us) | p95 (us) | p99 (us) | Throughput (ops/s ± CI) |
| --- | ---: | ---: | ---: | ---: |
| `priceSingleCached` | 2.300 | 3.000 | 5.096 | 403,306.8 ± 44,673.9 |
| `yieldSolveCached` | 38.080 | 48.448 | 90.368 | 25,207.0 ± 1,092.7 |
| `scheduleCached` / `Cold` | 0.100 | 0.100 | 0.100 | 43.9M / 322.5k (`136.1x`) |
| `batch10k` / `batch100k` | 22.2ms / 220.7ms | 27.3ms / 244.2ms | 38.5ms / 244.6ms | 43.8 / 4.2 batches/s |

12-thread throughput reached **`1,441,379 bonds/s`** (`5.95x`); 100k solver stress: **`0` failures**; JFR fixes cut 500k pricings from `4,036ms` to `1,991ms` (`2.03x`); Docker `make run`: `1m40.239s` cold (`0m5.598s` warm).

## 7. Trade-Off Analysis & Scalability Limits
`StrictMath` `double` loops over `BigDecimal` Taylor series trade precision beyond `1e-14` for `187.6x` throughput; Caffeine trades heap for `136.1x` lookup speedup. At **10x scale**, bottlenecks become JSON parsing/`BigDecimal` allocation, schedule-cache memory, and CPU saturation. **Remediation:** stream NDJSON or Protobuf batches, pass primitive-array (`double[]`/`long[]`) schedules directly to loops, shard hash-keyed caches, and horizontally scale stateless API replicas.

## 8. AI Assistance Audit Log
Developed with **Antigravity** (Google DeepMind; underlying model name not exposed by host environment); **QuantLib 1.38** served as an offline reference library (not an AI tool) for golden vectors. AI output was validated against QuantLib out-of-sample vectors, 15 jqwik invariants, and finite-difference risk cross-checks. Three recorded bugs from the notes: (1) **30/360 US EOM ordering:** `Thirty360UsDayCount` clamped Feb-28 (`d1=30`) before checking `d2==31 && d1>=30`, failing `DayCountConventionTest.matchesAllQuantLibGoldenVectors` (`feb28_to_mar31_nonleap`: `30L` vs. QuantLib `31L`); under ISDA 2006 / `Thirty360::USA`, the 31st-day check uses unadjusted `d1`. Reordering rules fixed it, guarded by `DayCountConventionTest.thirty360VariantsHandleFebruaryMonthEndsAnd31stDayRules`. (2) **Periodic Z-spread:** `CurvePricingService` multiplied `DF_curve(t)*(1+z/f)^(-ft)`, failing `CurvePricingServiceTest.matchesQuantLibGoldenCurvePricingAndZSpread` on `zSemi` (`zSpreadSemiAnnual`) by `2.48e-4` vs. `ZeroSpreadedTermStructure` because multiplicative compounding drops the `r*z` cross term; solving additive zero-rate spread via `YieldSolver.solveBracketed` fixed it (guarded by that test). (3) **30/360 US chaining:** `BondFlowSupport.project` chained `times[j]` across adjusted `paymentDate`s, drifting `0.0062` on `OOS-IN_SAMPLE-06` (`PRECEDING` to `2031-10-31`) while direct settlement chaining broke `thirty_360_us_discount` by `0.0196`. Stepping along unadjusted `sf.refEnd()` boundaries (`QuantLib CashFlows::npv`) resolved both, guarded by `OutOfSampleQuantLibTest.matches60IndependentSeedQuantLibOutOfSampleVectorsWithin1e8` and `PricingServiceTest.matchesAllQuantLibGoldenPricingAndRiskVectorsWithin1e8`.
