# ADR-0002: Hybrid Numeric Strategy (`BigDecimal` Boundary + `StrictMath` `double` Inner Loops)

- **Status:** Accepted
- **Date:** 2026-12-05
- **Context:** A bond pricing engine must balance exact financial arithmetic for cash flows and monetary outputs against high-throughput iterative root-finding (yield, Z-spread) and fractional-exponent discounting.

## Decision
1. **Cash-Flow Amounts and Boundary Outputs (`BigDecimal`):**
   - All cash-flow amounts (coupon interest, scheduled principal amortization, outstanding notional) are computed and stored as `BigDecimal` using an internal scale of `10` (with `RoundingMode.HALF_EVEN`).
   - All external monetary, yield, and risk outputs in domain results and JSON DTOs are represented as `BigDecimal` rounded with `RoundingMode.HALF_EVEN` to the configured output scale (default `8` for per-100 prices/rates/risk, or currency/instrument scale where specified).
   - Monetary values are serialized safely without lossy JSON `double` coercion.
2. **Discounting and Iterative Solver Inner Loops (`double` + `StrictMath`):**
   - Present-value discounting, analytic derivatives, duration/convexity summations, and iterative solvers (yield-to-maturity, Z-spread) execute in IEEE-754 `double` arithmetic using `StrictMath` (`StrictMath.pow`, `StrictMath.exp`, `StrictMath.log`) for all transcendental functions.
   - Final solver and pricing scalars are converted back to `BigDecimal` **once** at the boundary and rounded with `RoundingMode.HALF_EVEN`.
3. **Cross-Platform Determinism:**
   - Java 17+ (and thus Java 21) enforces strict floating-point semantics (`strictfp` everywhere) by default, and `StrictMath` guarantees identical bit-level transcendental results across CPU architectures and JVMs.

## Rationale
- `BigDecimal` in the Java standard library has no native fractional-exponent (`pow(double)`), `exp`, or `log` operations; implementing high-precision Taylor/CORDIC series in `BigDecimal` inside a yield solver loop would reduce batch throughput by 1–2 orders of magnitude.
- Using `double` with `StrictMath` keeps inner pricing loops allocation-free and fast while preserving ~15–17 significant decimal digits of precision (`ulp(100.0) ≈ 1.42e-14`), well below the `1e-12` yield solver tolerance and `1e-8` per-100-face reference agreement target against QuantLib.

## Verification & Error-Bound Plan
- Document and measure the maximum numerical deviation between the hybrid `double`/`StrictMath` path and a pure high-precision `BigDecimal` baseline (using `BigDecimal` `exp`/`ln` series) in Phase 9 benchmarks.
- Verify price and yield outputs against QuantLib golden vectors (`tests/resources/golden/`) within `1e-8` per 100 face value in Phase 4 and Phase 8.
