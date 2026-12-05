Antigravity Build Plan: Problem 1, High-Precision Bond Pricing Engine (Spring Boot)
Yubi Engineering Campus Challenge. Stack: Java 21, Spring Boot 3.x, Maven, Docker.
1. Master Prompt (paste first)
You are building a submission for the Yubi Engineering Campus Challenge, Problem 1: High-Precision Bond Pricing Engine: a deterministic, high-throughput bond pricing engine that handles market data, complex term-sheet conventions, day-count fractions, cash-flow schedules and price elasticity of demand.
Stack: Java 21, Spring Boot 3.x (one exact pinned release), Maven with the Maven Wrapper, JUnit 5, jqwik, JMH, Docker, Make.
Hard rules (violating any of these is disqualification):
1.  No hardcoded bonds, lookup tables of expected results, or logic keyed to sample data. All conventions (day-count, frequency, business-day rule, calendar, compounding) are driven by enums, strategies and config, because evaluators will run unseen term sheets, stress loads and out-of-sample data.
2.  Every dependency, plugin, Maven wrapper, Spring Boot version and Docker base image is pinned to an exact version. No ranges, no LATEST, no RELEASE, no -SNAPSHOT, no floating image tags (pin the base image by digest).
3.  Repo layout must be exactly: README.md, SUBMISSION.md, Dockerfile, src/, tests/ at the root. Because tests/ is mandatory, configure Maven with <testSourceDirectory>tests/java</testSourceDirectory> and test resources in tests/resources, and keep production code in src/main/java and src/main/resources.
4.  One command (make run) must build and run the solution end to end on sample data in under 3 minutes and then exit (no long-running server blocking the evaluator).
5.  Determinism: identical input produces bit-identical output across runs, threads and machines. No Instant.now(), no randomness (or seeded only), no HashMap iteration-order dependence in outputs. Use StrictMath instead of Math for transcendental functions in pricing paths. All monetary outputs use BigDecimal with explicit scale and RoundingMode.HALF_EVEN.
6.  Code is modular, documented with Javadoc on public APIs, and covered by automated unit, edge-case, property-based and invariant tests.
7.  Never commit anything after the freeze. Work on branch main, make small commits.
8.  Maintain docs/ai-log-notes.md: whenever you notice your own earlier output was wrong (bug, wrong assumption, failing test caused by your logic), append a dated entry with what was wrong, how it was detected, and the fix. Do not invent entries.
Work phase by phase. After each phase: run the full build and tests, report results, and wait for my go-ahead.
2. Requirements-to-evaluation traceability
Evaluation pillar
Weight
How this plan satisfies it
Correctness & System Invariants
35%
Phases 3, 4, 8: exact decimal math, solver with guaranteed convergence, 15+ invariants proven by property tests, golden vectors vs QuantLib, strict input validation
Software Engineering Rigor & Maintainability
25%
Phases 1, 2, 10, 11: layered modules, pinned builds, Docker, Makefile, CI-style make verify, Javadoc, clean README
Performance & Quantitative Depth
20%
Phase 9: JMH latency percentiles, batch throughput, scaling curve across threads, stated environment and baselines, statistical reporting
Technical Defense & Architectural Mastery
20%
Phases 12, 14: ADRs for each trade-off, 10x bottleneck analysis, defense Q&A drill, easily modifiable conventions
PDF requirement
Phase
Repo schema (README, SUBMISSION, Dockerfile, src, tests)
1, 11
One-command run in under 3 minutes
11
Strict dependency pinning
1, 11
Invariant test suite
8
No hardcoding, out-of-sample generalization
2 to 7, 8
SUBMISSION.md, 800 words max, 8 sections
13
AI audit log with at least one real flaw
12
Submission message (name, roll, problem, URL, SHA) and freeze
14
3. Phase 0: Decisions and scope lock
Goal: fix the scope so the agent does not drift.
Scope (in):
• Fixed-rate coupon bonds, zero-coupon bonds, bullet and amortizing redemption schedules.
• Odd (short or long) first and last coupons.
• Day counts: 30/360 US (Bond Basis), 30E/360, Actual/360, Actual/365 Fixed, Actual/Actual ISDA, Actual/Actual ICMA.
• Business-day conventions: Following, Modified Following, Preceding, Unadjusted. Holiday calendars loaded from data files, not hardcoded.
• Clean/dirty price, accrued interest, yield (street convention and compounding variants), duration, convexity, DV01.
• Market data: flat yields, quoted prices, and zero/discount curves with interpolation; Z-spread.
• Elasticity module (see Phase 6).
• Floating-rate and callable/putable bonds: stretch goals only, after everything else is done and tested.
Deliverable: docs/adr/0001-scope.md listing the above, plus docs/adr/0002-numeric-strategy.md recording this decision:
• Cash-flow amounts and all outputs: BigDecimal (scale 10 internal, rounded HALF_EVEN to configured output scale).
• Discounting and solver inner loops: double with StrictMath for speed and cross-platform determinism (Java 17+ floating point is strict by default). Final results are converted to BigDecimal once, at the boundary.
• Rationale: BigDecimal has no fractional-exponent function, and a pure-BigDecimal path would cost throughput. Document the error bound and test it against a high-precision reference.
Acceptance: both ADRs exist and are consistent with the rest of the plan.
4. Phase 1: Project scaffold and reproducibility
Goal: a repository that builds identically anywhere.
Tasks:
1.  Create repo yubi-challenge-<yourname-or-roll> with the mandated layout.
2.  Maven project with Maven Wrapper (mvnw), Java 21, exact Spring Boot parent version (pick one released 3.x version and pin it), exact versions for: spring-boot-starter-web, validation, actuator (optional), springdoc-openapi, JUnit 5, jqwik, AssertJ, JMH.
3.  Configure <testSourceDirectory>tests/java</testSourceDirectory> and test resources at tests/resources.
4.  Plugins pinned: compiler, surefire, spring-boot-maven-plugin, JMH shade plugin, maven-enforcer-plugin with rules requireJavaVersion, requirePluginVersions, and banDynamicVersions so unpinned versions fail the build.
5.  Package layout under src/main/java/com/yourname/bondengine:
    ◦ domain (immutable records: Bond, TermSheet, CashFlow, Money, Yield)
    ◦ convention (day-count, business-day, frequency, compounding strategies)
    ◦ calendar (holiday calendar loader and interface)
    ◦ schedule (cash-flow schedule generator)
    ◦ pricing (price, accrued, yield solver, risk measures)
    ◦ curve (market data, interpolation, bootstrapping, Z-spread)
    ◦ elasticity (demand and price-sensitivity module)
    ◦ api (controllers, DTOs, validation, error handling)
    ◦ cli (demo runner that exits)
    ◦ common (exceptions, numeric utilities)
6.  Add .gitignore, .editorconfig, LICENSE (optional).
Acceptance: ./mvnw -q clean verify passes on a clean checkout; enforcer fails if a dynamic version is introduced (verify by testing it once).
5. Phase 2: Domain model, conventions and calendars
Goal: every term-sheet convention is a pluggable, tested strategy.
Tasks:
1.  Immutable domain records with validation in constructors (face value > 0, coupon >= 0, issue < maturity, valid frequency, etc.). Invalid input throws a typed InvalidTermSheetException with a machine-readable error code.
2.  DayCountConvention interface with dayCount(start, end) and yearFraction(start, end, refStart, refEnd); one class per convention above, registered in an enum-keyed registry.
3.  Correct handling of: leap years, February month-end under 30/360 variants, Actual/Actual ISDA across year boundaries, Actual/Actual ICMA reference periods.
4.  BusinessDayConvention plus HolidayCalendar loaded from JSON/CSV files in src/main/resources/calendars/ (include a weekend-only calendar and a sample India calendar). Calendars must be loadable from a path at runtime so evaluators can supply their own.
5.  Frequency enum (ANNUAL, SEMI_ANNUAL, QUARTERLY, MONTHLY, ZERO).
Acceptance: unit tests per convention with edge dates (Feb 28/29, month ends, year boundaries, 31st-day rules). Golden vectors generated offline with QuantLib (Python, pinned version) stored in tests/resources/golden/ together with the generator script tools/generate_golden.py. These are test fixtures, not logic.
6. Phase 3: Cash-flow schedule generator
Goal: deterministic schedule for any valid term sheet.
Tasks:
1.  Generate coupon dates by stepping backward from maturity (standard convention) or forward from a specified first-coupon date, with short and long stub support.
2.  Apply business-day adjustment to payment dates, while accrual periods follow the unadjusted or adjusted rule given by the term sheet.
3.  Coupon amount per period = face (or outstanding notional) x rate x day-count year fraction. Support amortization schedules (list of principal repayments by date).
4.  Output: ordered immutable list of CashFlow(accrualStart, accrualEnd, paymentDate, interest, principal, outstandingNotional).
5.  Cache schedules by term-sheet hash in a bounded, thread-safe cache (Caffeine, pinned version) since repricing the same bond with many yields is the hot path. Cache must never change results.
Acceptance: sum of principal equals face; payment dates are strictly increasing; first accrual start equals issue/first accrual date; last payment equals maturity (adjusted); schedule is identical across 1000 repeated and concurrent generations.
7. Phase 4: Pricing core
Goal: correct, fast price, accrued interest, yield and risk.
Formulation (put this in SUBMISSION.md section 4):
• Dirty price = sum of CF_i x DF(t_i), where for a periodic yield y with frequency f, DF(t) = (1 + y/f)^(-f t) and t is measured from the settlement date using the bond's convention.
• Accrued interest = coupon x (days from last coupon date to settlement) / (days in the coupon period) under the bond's day-count; clean price = dirty price minus accrued.
• Ex-coupon handling and settlement lag (T+n business days) are configuration, not constants.
• Yield from price: find y such that Price(y) = target. Price is monotonically decreasing in y for positive cash flows, so use a bracketed hybrid solver: Newton-Raphson steps with analytic derivative, falling back to bisection (or Brent) whenever a step leaves the bracket. Tolerance 1e-12 on yield, max iterations bounded, typed YieldNotFoundException if no bracket exists (e.g., price <= 0).
• Risk: Macaulay duration, modified duration, convexity (analytic), DV01 (price change for 1 bp). Verify analytics against central finite differences in tests.
• Zero-coupon bonds and bonds in their final coupon period (single cash flow) use the same code path with no special-case hardcoding.
Tasks: implement PricingService as a stateless, thread-safe component; price(TermSheet, settlementDate, yield), yield(TermSheet, settlementDate, cleanPrice), risk(...). Return a PricingResult with clean, dirty, accrued, yield, durations, convexity, DV01 and the exact conventions used (for auditability).
Acceptance: all Phase 8 invariants pass for this module; matches QuantLib golden vectors to 1e-8 on price per 100 face (document the exact tolerance and why).
8. Phase 5: Market data and curves
Goal: price from a curve, not just a flat yield.
Tasks:
1.  MarketData input: valuation date, a list of (tenor or date, zero rate or discount factor) pillars, or par instruments to bootstrap.
2.  Interpolation strategies (pluggable): linear on zero rates, log-linear on discount factors, monotone cubic (stretch). Extrapolation policy configurable (flat or error).
3.  Price a bond off the curve: sum of CF x DF(curve, t). Compute Z-spread by solving for the constant spread that reprices to a market price (reuse the bracketed solver).
4.  Validate market data: sorted unique tenors, positive discount factors, DF non-increasing (warn or reject, configurable), stale-date checks against the supplied valuation date (never the system clock).
Acceptance: flat curve reproduces flat-yield pricing; Z-spread repricing round-trips; invalid curves rejected with clear codes.
9. Phase 6: Price elasticity module
Goal: a defensible interpretation of "price elasticity of demand" (the PDF is vague, so document your assumptions explicitly in SUBMISSION.md).
Two complementary parts:
1.  Price-yield elasticity (analytic): E = (dP/P) / (dy/y) = -ModifiedDuration x y. Report alongside the risk measures; verify against finite differences.
2.  Demand elasticity (empirical): input is a list of investor orders or bids (price or yield, quantity) for an issue. Fit a constant-elasticity demand curve ln(Q) = a + e ln(P) by OLS and return elasticity e, standard error, 95% confidence interval and R squared. Also compute arc elasticity between adjacent points. Provide a suggestClearingPrice(targetQuantity) that solves the fitted curve for the price meeting the target quantity, and the revenue-maximizing price where elasticity = -1, with a guard when the fit is unreliable (too few points, R squared below a configurable threshold, non-negative slope).
Rules: isolate it in the elasticity package, no dependency back into pricing correctness paths, no synthetic data generated inside the engine (sample data lives in tests/resources and data/sample).
Acceptance: recovers known elasticity from synthetic data generated in tests with a seeded RNG (within the confidence interval); degenerate inputs (all equal prices, one point, zero quantities) fail with clear errors.
10. Phase 7: API, CLI and UI
Goal: usable from the user's point of view.
REST endpoints (Spring Boot, Bean Validation on every DTO):
• POST /api/v1/price (term sheet + yield or curve -> full result)
• POST /api/v1/yield (term sheet + clean price -> yield)
• POST /api/v1/schedule (term sheet -> cash-flow schedule)
• POST /api/v1/risk
• POST /api/v1/price/batch (array of requests; per-item success or error so one bad bond never fails the batch; order preserved)
• POST /api/v1/curve/zspread
• POST /api/v1/elasticity/demand
• GET /actuator/health
Other rules:
• Global @RestControllerAdvice returning RFC 7807 problem responses with stable error codes.
• Request size limits and batch size limit (configurable) to prevent resource exhaustion.
• Decimal values in JSON as strings or BigDecimal (never lossy doubles); document the choice.
• OpenAPI/Swagger UI at /swagger-ui.html serves as the interface (section 3 of SUBMISSION.md). Optionally add a single static page with a form that calls /price and shows the cash-flow table. Keep it minimal.
• cli package: a demo Spring profile runs CommandLineRunner that reads data/sample/*.json, prices every bond, prints a results table and writes out/results.json, then exits with code 0 (non-zero on any invariant failure).
Acceptance: MockMvc integration tests for every endpoint including malformed JSON, missing fields, huge batch, mixed valid and invalid items.
11. Phase 8: Tests and invariants (35% + 25% of grade)
Goal: empirical proof of correctness. Tests live in tests/java.
Invariant suite (property-based with jqwik, 1000+ generated cases each, fixed seed printed on failure):
1.  Round trip: yield(price(y)) = y within tolerance.
2.  Round trip: price(yield(p)) = p within tolerance.
3.  Clean + accrued = dirty, exactly (BigDecimal equality at output scale).
4.  Price strictly decreases as yield increases (monotonicity).
5.  Price is convex in yield (second difference >= 0) for positive-coupon bullet bonds.
6.  Par bond: coupon rate = yield on a coupon date gives price = face.
7.  Zero-coupon: price = face x DF; duration = time to maturity.
8.  Sum of principal cash flows = face; no negative cash flows.
9.  Accrued interest is 0 on a coupon date, and never exceeds the coupon amount.
10.  Duration analytic vs finite-difference agreement; DV01 consistent with duration.
11.  Determinism: same request 10,000 times (and across 16 threads) yields byte-identical JSON; result hash compared.
12.  Cache transparency: results identical with cache on, off and under concurrent access.
13.  Batch order preservation and per-item error isolation.
14.  Calendar rule: no payment date lands on a holiday or weekend when an adjusting convention is selected.
15.  Z-spread = 0 when the market price equals the curve price.
Edge cases and adversarial inputs (explicit tests): Feb 29 maturity or issue, month-end rolls (Jan 31 -> Feb), coupon date on holiday at year-end, maturity before issue, settlement after maturity, settlement on coupon date, ex-coupon window, zero or negative coupon, extreme yields (-5%, 1000%), price near zero, very long maturity (100 years), very short stub (1 day), 1e12 face value, NaN and Infinity in JSON, duplicate curve pillars, unsorted curve, empty batch, 100k-item batch.
Out-of-sample generalization test: a test that builds random but valid term sheets across all convention combinations and compares against QuantLib golden vectors generated from a different random seed than the one used during development.
Coverage: JaCoCo (pinned) with an enforced minimum (target 85% line, 100% on convention and pricing).
Acceptance: make test green; coverage report generated to target/site/jacoco.
12. Phase 9: Performance and benchmarks (20% of grade)
Goal: quantitative, honest, reproducible numbers.
Tasks:
1.  JMH benchmarks in a separate source set or module: price (single), yield solve, schedule generation (cold and cached), batch of 10k and 100k bonds.
2.  Report p50 / p95 / p99 latency (use JMH SampleTime mode), throughput (ops/s), and error bars. Include warm-up and fork settings.
3.  Thread-scaling test: throughput at 1, 2, 4, 8, N threads (use virtual threads or a fixed pool; document the choice).
4.  Baselines to compare: naive BigDecimal-only implementation vs the hybrid implementation (speed and max numeric deviation), and uncached vs cached schedules.
5.  Solver statistics: mean and max iterations, convergence failure rate across 100k random inputs.
6.  make bench writes results to docs/benchmarks.md (generated, includes CPU model, core count, RAM, JVM version and flags, OS, date). Report only numbers you actually measured.
7.  Profile once (JFR or async-profiler) and note the top 3 hot spots and what you fixed.
Acceptance: benchmarks run with one command; document states environment and data assumptions.
13. Phase 10: Packaging, one-command run and pinning (mandates 1 and 2)
Tasks:
1.  Dockerfile (multi-stage): build stage with a pinned Maven/JDK 21 image by digest, dependency layer cached (copy pom.xml first, mvnw dependency:go-offline), build with tests skipped in image (tests run via make test) to stay inside the 3-minute budget; runtime stage with a pinned JRE 21 image by digest, non-root user, HEALTHCHECK.
2.  Makefile targets:
    ◦ make run: builds the image, runs the demo profile on data/sample, prints a results table, exits.
    ◦ make test, make bench, make serve (starts the API server), make verify (build + tests + enforcer + word-count check), make wordcount (fails if SUBMISSION.md exceeds 800 words).
3.  Time make run from a cold Docker cache and a warm one; record both in the README. If the cold run exceeds 3 minutes, reduce build work (skip tests and Javadoc in image, trim dependencies).
4.  data/sample/ contains at least 20 varied sample bonds (different conventions, stubs, zero-coupon, amortizing) and 2 sample curves, plus a sample order book for elasticity.
5.  Verify on a fresh clone in a fresh directory with no local Maven cache.
Acceptance: make run exits 0 with correct output in under 3 minutes on a clean machine.
14. Phase 11: Documentation (README and SUBMISSION.md)
README.md must contain: one-paragraph overview, architecture diagram (Mermaid), request-flow description, the single run command, how to run tests and benchmarks, API summary with curl examples, configuration reference, project structure, and the cold/warm run timings.
SUBMISSION.md (strict limit 800 words; enforced by make wordcount):
Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: <full name>
Institution & Roll Identifier: <college | roll number>
GitHub Repository Link: <url>
Target Commit Hash: <7-40 char SHA>

1. Problem Definition            (~80 words)
2. Solution Approach with usecase (~120 words: step-by-step user flow, 2-3 trade-offs with rationale)
3. User Interface Design         (~40 words: Swagger UI, CLI demo, optional form)
4. System Architecture & Technical Approach (~150 words: price/accrued/yield formulas, solver choice, data structures, hybrid numerics, caching)
5. Invariants, Concurrency & Edge Conditions (~120 words: top invariants, thread-safety, adversarial cases tested)
6. Empirical Benchmarks & Performance Metrics (~100 words: table of p50/p95/p99, throughput, environment, assumptions)
7. Trade-Off Analysis & Scalability Limits (~100 words: trade-offs, bottlenecks at 10x and remediation)
8. AI Assistance Audit Log       (~90 words: tools used, at least one real flawed output with diagnosis and fix)
Keep the detail in docs/ (ADRs, benchmarks) and link to it, since the word limit is strict.
10x scale analysis to include: at 10x batch size the bottlenecks are JSON (de)serialization and BigDecimal allocation, schedule-cache memory, and single-node CPU. Remediation: stream NDJSON, binary protocol (Protobuf) for batch, primitive-array schedule representation, sharded caches keyed by term-sheet hash, horizontal scale-out behind a load balancer since the service is stateless.
15. Phase 12: AI Assistance Audit Log (mandatory)
• Keep docs/ai-log-notes.md updated throughout the build (Master Prompt rule 8).
• At the end, list every AI tool used (e.g., Antigravity with the model name it reports, any chat assistants).
• Select at least one genuine incident where AI-generated code was wrong. Typical places to look, because they are classic failure points: Actual/Actual ISDA across leap-year boundaries, 30/360 end-of-February rules, accrued interest with stubs, Newton solver divergence for deep discount bonds, business-day adjustment of the final payment, BigDecimal division without a MathContext, using Math.pow (non-deterministic across platforms) instead of StrictMath, HashMap ordering leaking into output.
• For the entry, write: what the AI produced, the symptom or failing test, your diagnosis, the fix, and the regression test you added. Do not fabricate one; reviewers will probe it in the defense.
16. Phase 13: Final verification checklist
[ ] Fresh clone builds and make run succeeds in under 3 minutes (cold cache)
[ ] No dynamic versions anywhere (pom, Dockerfile digests, Python tooling for golden vectors pinned)
[ ] Repo root contains exactly README.md, SUBMISSION.md, Dockerfile, src/, tests/ (plus Makefile, mvnw, pom.xml, data/, docs/, tools/)
[ ] All invariant tests pass; coverage thresholds met
[ ] No hardcoded expected values in src/; no bond-specific branches
[ ] Benchmarks regenerated on the machine described in the report
[ ] SUBMISSION.md is 800 words or fewer, all 8 sections plus header filled
[ ] AI audit log includes a real incident
[ ] README run command matches the Makefile exactly
[ ] Repository is public (or reviewers have been granted access)
17. Phase 14: Freeze and submission
1.  Finish and push well before Sunday 5:00 PM IST (confirm the exact date with your coordinator; the PDF only says "Sunday").
2.  Tag the release: git tag submission-final and record the SHA with git rev-parse HEAD.
3.  Clone that exact SHA into a new folder and run make run and make test one last time.
4.  Send your campus coordinator: full name and roll number; "Problem 1 - High-Precision Bond Pricing Engine"; the repository URL; the full commit SHA.
5.  Do not push anything after the cutoff to the submitted branch.
6.  Put the SHA into SUBMISSION.md before freezing only if you do it in a commit prior to the SHA you submit. Simplest approach: put the SHA of the commit just before the doc commit, or submit the SHA of the commit that contains the filled header (commit first, then copy the SHA into the message, not into the file).
18. Defense preparation (20% of grade)
Be ready to explain and live-modify:
• Why a hybrid double + BigDecimal design, and the error bound you measured.
• Why StrictMath, and what breaks determinism otherwise.
• How Newton + bisection guarantees convergence and what happens with no bracket.
• Each day-count rule with a worked example, especially 30/360 end-of-month and Actual/Actual ISDA.
• How stubs are generated and how the schedule changes if the evaluator changes frequency or adds a holiday.
• How you would add a new convention (for example, a new day-count) in under 10 minutes: one class plus one registry entry plus tests.
• How you would add a callable bond or floating coupon given your abstractions.
• Cache correctness and thread-safety, and the batch endpoint's failure isolation.
• Your elasticity definition, its assumptions, and its limits.
• The 10x bottlenecks and your remediation architecture.
• The AI incident from your audit log, in detail.
19. Suggested order if time is short
If you run out of time, protect the scoring-heavy pieces in this order: Phase 1, 2, 3, 4 (core correctness), Phase 8 (invariants), Phase 10 (one-command run, pinning), Phase 11 (docs), then Phase 9 (benchmarks), Phase 5, 6 and 7, and finally any stretch goals. A smaller engine that is provably correct and runs in one command beats a larger one that fails the container build.