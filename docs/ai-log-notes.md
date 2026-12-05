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
