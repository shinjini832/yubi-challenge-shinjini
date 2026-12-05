# Empirical Performance & Benchmark Report

## 1. Measurement Environment & Assumptions
- **Timestamp:** 2026-12-05T13:54:36.6636702+05:30
- **CPU Model:** 13th Gen Intel(R) Core(TM) i5-1335U
- **Logical Cores:** 12
- **Physical RAM:** 15.7 GiB
- **OS:** Windows 11 10.0 (amd64)
- **JVM:** Oracle Corporation 21.0.1 (Java HotSpot(TM) 64-Bit Server VM 21.0.1+12-LTS-29)
- **JVM Flags:** `-Xms512m -Xmx2g`
- **JMH Configuration:** `forks=1`, `warmupIterations=3 (1s)`, `measurementIterations=5 (1s)`, modes `SampleTime` (microseconds) and `Throughput` (ops/s), 99.9% confidence intervals.
- **Benchmark Bond Assumption:** 10Y semi-annual fixed-rate bond (`ACT_ACT_ICMA`, `MODIFIED_FOLLOWING`, `IN_SAMPLE` calendar, 20 cash flows); 10k/100k batches cycle across 64 distinct cached term sheets.

## 2. JMH Latency Percentiles & Throughput

| Benchmark | p50 (us) | p95 (us) | p99 (us) | Mean ± 99.9% CI (us) | Throughput (ops/s ± 99.9% CI) |
| --- | ---: | ---: | ---: | ---: | ---: |
| `batch100k` | 220725.248 | 244187.136 | 244580.352 | 222560.256 ± 7328.103 | 4.2 ± 0.4 |
| `batch10k` | 22216.704 | 27256.422 | 38508.954 | 22944.833 ± 790.798 | 43.8 ± 2.6 |
| `naiveBigDecimalPriceSingle` | 410.112 | 630.784 | 1205.391 | 452.809 ± 4.997 | 2,149.8 ± 479.2 |
| `priceSingleCached` | 2.300 | 3.000 | 5.096 | 2.695 ± 0.110 | 403,306.8 ± 44,673.9 |
| `priceSingleViaTermSheetCached` | 2.700 | 4.096 | 13.305 | 3.516 ± 0.152 | 404,121.1 ± 25,923.7 |
| `scheduleCached` | 0.100 | 0.100 | 0.100 | 0.072 ± 0.032 | 43,903,793.8 ± 2,989,476.9 |
| `scheduleCold` | 2.900 | 3.900 | 7.800 | 3.446 ± 0.132 | 322,499.2 ± 27,493.2 |
| `yieldSolveCached` | 38.080 | 48.448 | 90.368 | 41.093 ± 0.440 | 25,207.0 ± 1,092.7 |

## 3. Baseline Comparisons

- **Hybrid (`double` + `StrictMath`) vs. Pure `BigDecimal` (DECIMAL128 Taylor series):** **187.6x speedup** (`403,306.8` ops/s vs `2,149.8` ops/s).
- **Numeric Deviation Across 1,000 Varied Bonds (1Y–30Y, all 6 day counts, all 3 compoundings):** max clean price difference = `0.000e+00` per 100 face; max dirty price difference = `0.000e+00` per 100 face (all within `1e-8` output scale).
- **Schedule Cache (`Caffeine` vs. Uncached):** **136.1x speedup** (`43,903,793.8` ops/s vs `322,499.2` ops/s).

## 4. Thread-Scaling Curve (Fixed Platform Thread Pool)

Using `Executors.newFixedThreadPool(threads)` for CPU-bound pricing avoids virtual-thread carrier scheduling overhead while bounding context switches to core count.

| Threads | Total Pricings | Elapsed (ms) | Throughput (bonds/s) | Speedup vs 1T |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 100,000 | 412.74 | 242,284 | 1.00x |
| 2 | 200,000 | 386.48 | 517,494 | 2.14x |
| 4 | 400,000 | 544.71 | 734,335 | 3.03x |
| 8 | 800,000 | 635.97 | 1,257,914 | 5.19x |
| 12 | 1,200,000 | 832.54 | 1,441,379 | 5.95x |

## 5. Yield Solver Statistics Across 100,000 Random Inputs

- **Inputs Evaluated:** 100,000 random bonds (1Y–45Y maturities, yields in `[-4%, +50%]`, all day counts & frequencies)
- **Convergence Failures:** 0 (`0.0000%`)
- **Iterations:** mean = `26.79`, p95 = `36`, p99 = `38`, max = `49`
- **Max Yield Error vs Ground Truth:** `4.992e-13`

## 6. JFR Profiling Hot Spots & Optimizations

Profiled with JDK 21 Flight Recorder (`-XX:StartFlightRecording=settings=profile`) running `ProfileWorkload` (500,000 `PricingService.price` calls over 64 distinct 3Y–12Y semi-annual `ACT_ACT_ICMA` / `IN_SAMPLE` bonds):

| Metric | Before Optimization | After Optimization | Change |
| --- | ---: | ---: | ---: |
| Standalone wall-clock elapsed | 4,036 ms | 1,991 ms | -50.7% (2.03x faster) |
| `jdk.ExecutionSample` count | 157 | 66 | -58.0% |
| `jdk.ObjectAllocationSample` count | 1,320 | 540 | -59.1% |
| `jdk.YoungGarbageCollection` count | 26 | 9 | -65.4% |
| `FdLibm$Pow.compute` CPU samples | 51 (32.48%) | 13 (19.70%) | -74.5% samples |
| `SHA2.implCompress` CPU samples | 21 (13.38%) | 0 (0.00%) | -100.0% (eliminated) |

Top 3 hot spots identified and resolved:

1. **Redundant `StrictMath.pow` calls (`FdLibm$Pow.compute`: 51 samples / 32.48% -> 13 samples):** `PricingService.price` evaluated `StrictMath.pow` 3x per cash flow (discount factor + 1st/2nd derivatives), and `YieldSolver` evaluated it 2x per cash flow per Newton iteration. Added fused `CompoundingConvention.evaluatePriceAndRisk` and `evaluatePriceAndFirstDerivative` to compute each transcendental once per cash flow and derive analytical derivatives via multiplication.
2. **SHA-256 & string/stream allocation in `ScheduleCacheKey` (`SHA2.implCompress`: 21 samples / 13.38% -> 0; >60% of JFR allocation pressure -> 0.27%):** Every cache lookup allocated `MessageDigest.getInstance("SHA-256")`, formatted `LocalDate.toString()`, encoded UTF-8 byte arrays, and stream-sorted calendar sets. Precomputed `cachedHashCode` in `ConfigurableHolidayCalendar` and switched `ScheduleCacheKey` to allocation-free structural hashing while keeping full field-level `equals()`.
3. **Duplicate day-count & `LocalDate` epoch work (`IsoChronology.isLeapYear`: 22 -> 16 samples; `ActualActualIcmaDayCount.yearFraction`: 6 -> 0 samples):** `BondFlowSupport.project` invoked `yearFraction` twice per unshifted coupon period and allocated `BigDecimal.add()` temporaries for interest-only coupons, while `ActualActualIcmaDayCount` recomputed `toEpochDay()` on unchanged reference dates. Deduplicated boundary `yearFraction` calls, bypassed zero-principal `BigDecimal.add()`, and cached `toEpochDay()` values with an exact-period fast path.

