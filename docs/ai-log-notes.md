# AI Assistance Audit Log Notes

This file records genuine mistakes, wrong assumptions, or bugs produced by AI assistance during development, along with how each was detected, diagnosed, and fixed (per Master Prompt Rule 8). Entries are added only when a real issue occurs; no entries are fabricated.

---

## 2026-12-05 — 30/360 US End-of-February + 31st-Day Rule Ordering Bug
- **Phase:** Phase 2 (Day-count conventions)
- **What was wrong:** In `Thirty360UsDayCount.java`, the February end-of-month adjustment (`if (startLastFeb) d1 = 30;`) was applied *before* the 31st-day check (`if (d2 == 31 && d1 >= 30) d2 = 30;`). For `2023-02-28` to `2023-03-31`, setting `d1 = 30` first caused `d2` (31) to be clamped to `30`, yielding `30` days instead of `31`.
- **How it was detected:** `DayCountConventionTest.matchesAllQuantLibGoldenVectors` failed against the QuantLib `1.38` (`Thirty360(Thirty360.USA)`) golden fixture (`feb28_to_mar31_nonleap`: expected `31L`, actual `30L`).
- **Diagnosis & Fix:** Under ISDA 2006 / QuantLib `Thirty360::USA`, the `d2 == 31 && d1 >= 30` adjustment checks the pre-February-adjusted `d1` (so `d1 = 28 < 30` leaves `d2 = 31`), and the February end-of-month clamping runs after the 31st-day check. Reordered the rules in `Thirty360UsDayCount.java` and added an explicit assertion in `DayCountConventionTest.java`.

## 2026-12-05 — QuantLib Shared Calendar Store in Golden Generator & 2nd-Derivative Step Size
- **Phase:** Phase 2 (Golden fixtures and unit tests)
- **What was wrong:**
  1. In `tools/generate_golden.py`, `weekend_cal = ql.WeekendsOnly()` and `india_cal = ql.WeekendsOnly()` shared QuantLib's global `WeekendsOnly` holiday store, so adding Indian holidays to `india_cal` mutated `weekend_cal` as well (`BusinessDayConventionTest` caught `2025-08-15` unexpectedly treated as a holiday under `WEEKEND_ONLY`).
  2. In `FrequencyAndCompoundingTest`, using `h = 1e-6` for a second-order central difference in IEEE-754 `double` introduced catastrophic cancellation error (`~1.5e-4`) against the exact analytic 2nd derivative.
- **Fix:** Evaluated `WEEKEND_ONLY` vectors in `tools/generate_golden.py` before adding holidays for `IN_SAMPLE`, and used `h = 1e-4` for the second-order finite-difference check in `FrequencyAndCompoundingTest`.

## 2026-12-05 — Multiplicative vs. Additive Z-Spread Under Periodic Compounding & Spline Bootstrap Coupling
- **Phase:** Phase 5 (Market data, curves, and Z-spread)
- **What was wrong:**
  1. In `CurvePricingService`, Z-spread was initially applied multiplicatively as `DF_curve(t) * (1 + z/f)^(-f*t)` for periodic spreads. For continuous spreads this equals `exp(-(r + z)t)`, but for periodic spreads it omits the `r * z` cross term relative to adding `z` directly to the curve's periodic-equivalent zero rate `(1 + (r(t) + z)/f)^(-f*t)`.
  2. In `CurveBootstrapper`, sequential single-pass bootstrapping with `MONOTONE_CUBIC_ZERO` did not re-solve earlier pillars after adding later pillars changed the Fritsch-Carlson Hermite tangents, leaving a `~7e-4` repricing error on intermediate par bonds.
- **How it was detected:** `CurvePricingServiceTest.matchesQuantLibGoldenCurvePricingAndZSpread` flagged a `2.48e-4` mismatch on `zSemi` vs QuantLib `1.38` (`ZeroSpreadedTermStructure`), and `bootstrapsCurveFromParInstrumentsAndRepricesToPar` caught `99.99930277` vs `100.0`.
- **Fix:** Updated `CurvePricingService` to add `z` to the spread-compounded zero rate via `YieldSolver.solveBracketed(...)`, and added fixed-point refinement in `CurveBootstrapper` for `MONOTONE_CUBIC_ZERO`.

## 2026-12-05 — Zero-Coupon ACT/ACT ICMA Reference Period Anchoring
- **Phase:** Phase 8 (Out-of-sample QuantLib generalization test)
- **What was wrong:** In `ScheduleGenerator.buildCouponPeriods`, a zero-coupon bond (`Frequency.ZERO`) passed `(datedDate, maturityDate)` as the `(refStart, refEnd)` reference period. For a 3-year zero-coupon bond priced under `ACT_ACT_ICMA`, this treated the entire 3-year span (including a leap day) as a single multi-year reference period instead of standard 1-year ICMA annual notional periods anchored at maturity.
- **How it was detected:** `OutOfSampleQuantLibTest.matches60IndependentSeedQuantLibOutOfSampleVectorsWithin1e8` failed on `OOS-WEEKEND_ONLY-29` (2025-09-22 to 2028-09-22, `ZERO`, `ACT_ACT_ICMA`): engine gave `79.07230636` vs QuantLib `79.072399695107` (difference `9.33e-5`), while all 59 other out-of-sample vectors passed within `1e-8`.
- **Fix:** Updated `ScheduleGenerator` for `Frequency.ZERO` to set `(refStart, refEnd) = (maturityDate - 12 months, maturityDate)`, matching QuantLib's annual ICMA reference-period fallback.

## 2026-12-05 — 30/360 US Chained Year-Fraction Drift on Adjusted Payment Dates
- **Phase:** Phase 8 (Out-of-sample QuantLib generalization test)
- **What was wrong:** `BondFlowSupport.project` initially chained `times[j]` across *adjusted* `paymentDate`s (`prevDate = cf.paymentDate()`). When `PRECEDING` moved a `30/360 US` coupon onto `2031-10-31`, chaining across `2031-10-31` introduced a 1-day drift (`OOS-IN_SAMPLE-06` differed by `0.0062`), whereas switching `30/360 US` to direct `yearFraction(settlementDate, paymentDate)` broke end-of-February `thirty_360_us_discount` (`0.0196` difference) because `30/360 US` IS chained at regular coupon boundaries.
- **How it was detected:** `OutOfSampleQuantLibTest` (`OOS-IN_SAMPLE-06`) and `PricingServiceTest` (`thirty_360_us_discount`) exposed the two sides of the discrepancy against QuantLib `1.38`.
- **Fix:** In `BondFlowSupport.project`, step the cumulative discounting clock along unadjusted coupon reference boundaries (`sf.refEnd()`) and measure each payment date relative to the previous coupon boundary (`lastRefDate -> cf.paymentDate()`), matching QuantLib `CashFlows::npv` uniformly across all conventions with no convention-specific branches.

## 2026-12-05 — Epoch Variable Typo in `ActualActualIcmaDayCount` Backward Stub Optimization
- **Phase:** Phase 9 (JFR optimization)
- **What was wrong:** While replacing repeated `ChronoUnit.DAYS.between` calls with cached `toEpochDay()` variables in `ActualActualIcmaDayCount.computeForward`, the final partial-period numerator in the backward-stub loop subtracted `newRefStartEpoch` instead of `d1Epoch` (`curEndEpoch - newRefStartEpoch`), overcounting long first stubs as a full reference period (`1.0`).
- **How it was detected:** Running `.\mvnw.cmd test` immediately flagged `DayCountConventionTest.matchesAllQuantLibGoldenVectors` (`long_first_stub_backwards`: `1.0` vs `0.703804347826087`), along with downstream `ScheduleGeneratorTest`, `PricingServiceTest`, and `OutOfSampleQuantLibTest` (`OOS-WEEKEND_ONLY-29`) assertions.
- **Fix:** Corrected the numerator to `curEndEpoch - d1Epoch`.
