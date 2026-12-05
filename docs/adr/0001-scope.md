# ADR-0001: Engine Scope and Convention Boundaries

- **Status:** Accepted
- **Date:** 2026-12-05
- **Context:** Yubi Engineering Campus Challenge, Problem 1 — High-Precision Bond Pricing Engine. We need a clear scope lock before scaffolding the engine so design, conventions, and verification stay focused and free of scope drift.

## Decision

### In Scope (Core Deliverables)
1. **Instrument Types & Redemption Structures:**
   - Fixed-rate coupon bonds and zero-coupon bonds.
   - Bullet and amortizing principal redemption schedules.
   - Odd (short or long) first and last coupon stubs.
2. **Conventions (Strategy- and Config-Driven):**
   - **Day-count conventions:** `30/360 US` (Bond Basis), `30E/360`, `Actual/360`, `Actual/365 Fixed`, `Actual/Actual ISDA`, `Actual/Actual ICMA`.
   - **Frequencies:** `ANNUAL`, `SEMI_ANNUAL`, `QUARTERLY`, `MONTHLY`, `ZERO`.
   - **Business-day conventions:** `FOLLOWING`, `MODIFIED_FOLLOWING`, `PRECEDING`, `UNADJUSTED`.
   - **Holiday calendars:** Loaded from external JSON/CSV files (bundled sample calendars in `src/main/resources/calendars/`, plus runtime path loading for evaluator-supplied calendars).
   - **Ex-coupon and settlement lag (`T+n`):** Configurable term-sheet / request parameters, never hardcoded constants.
3. **Pricing, Yield, and Risk Measures:**
   - Dirty price, accrued interest, and clean price.
   - Yield to maturity (street convention and compounding variants) via a deterministic, bracketed hybrid Newton-Raphson + bisection solver.
   - Analytic Macaulay duration, modified duration, convexity, and DV01.
4. **Market Data, Curves, and Spreads:**
   - Valuation-date-anchored curves with sorted unique tenors/dates, zero rates or discount factors, and par-instrument bootstrapping.
   - Pluggable interpolation (linear on zero rates, log-linear on discount factors, monotone cubic as a stretch) and configurable extrapolation (`FLAT` or `ERROR`).
   - Curve-based pricing and Z-spread solving.
5. **Price Elasticity Module:**
   - Isolated `elasticity` module with no coupling into core pricing correctness paths.
   - Analytic price-yield elasticity alongside risk measures.
   - Empirical demand elasticity via OLS fit of $\ln(Q) = a + e \ln(P)$ with standard error, 95% confidence interval, $R^2$, arc elasticity, clearing price solver, and revenue-maximizing price ($e = -1$) with reliability guards.
6. **Interfaces & Reproducibility:**
   - Spring Boot 3.x REST API with Bean Validation, RFC 7807 error responses, OpenAPI/Swagger UI, and a CLI runner (`demo` profile) that processes `data/sample/` and exits.
   - Fully pinned Maven + Docker build runnable via a single `make run` command in under 3 minutes.

### Stretch Goals (Only After Core Scope Is Complete and Verified)
- Floating-rate coupon bonds.
- Callable / putable bonds.

### Out of Scope / Hard Constraints
- No hardcoded bond identifiers, lookup tables of expected prices/yields, or sample-specific branches.
- No non-deterministic behavior (`Instant.now()`, unseeded randomness, `HashMap` iteration order in serialized output, or `Math` instead of `StrictMath` in pricing paths).

## Consequences
- All conventions live behind enum-keyed registries and strategy interfaces so adding a new convention requires one class, one registry registration, and targeted unit tests.
- Stretch goals will not be started until core correctness invariants (Phase 8) and one-command packaging (Phase 10) are green.
