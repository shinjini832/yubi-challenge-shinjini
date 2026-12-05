#!/usr/bin/env python3
"""Out-of-sample QuantLib golden vector generator using an independent random seed.

Builds random valid term sheets across all convention combinations and exports
QuantLib 1.38 reference prices, accrued interest, durations, and convexity to
tests/resources/golden/out_of_sample_vectors.json.
"""

from __future__ import annotations

import datetime as dt
import json
from pathlib import Path
import random
import QuantLib as ql


SEED = 20260719
NUM_CASES_PER_CALENDAR = 30

REPO_ROOT = Path(__file__).resolve().parent.parent.parent
OUT_PATH = REPO_ROOT / "tests" / "resources" / "golden" / "out_of_sample_vectors.json"
INDIA_CAL_PATH = REPO_ROOT / "src" / "main" / "resources" / "calendars" / "india-sample.json"


def to_ql_date(d: dt.date) -> ql.Date:
    return ql.Date(d.day, d.month, d.year)


def generate_batch(cal_id: str, calendar: ql.Calendar, rng: random.Random, count: int) -> list[dict]:
    day_counts = {
        "THIRTY_360_US": ql.Thirty360(ql.Thirty360.USA),
        "THIRTY_E_360": ql.Thirty360(ql.Thirty360.EurobondBasis),
        "ACT_360": ql.Actual360(),
        "ACT_365_FIXED": ql.Actual365Fixed(),
        "ACT_ACT_ISDA": ql.ActualActual(ql.ActualActual.ISDA),
        "ACT_ACT_ICMA": ql.ActualActual(ql.ActualActual.ISMA),
    }
    frequencies = {
        "ANNUAL": ql.Annual,
        "SEMI_ANNUAL": ql.Semiannual,
        "QUARTERLY": ql.Quarterly,
        "MONTHLY": ql.Monthly,
        "ZERO": ql.Annual,
    }
    bdcs = {
        "FOLLOWING": ql.Following,
        "MODIFIED_FOLLOWING": ql.ModifiedFollowing,
        "PRECEDING": ql.Preceding,
        "UNADJUSTED": ql.Unadjusted,
    }
    compoundings = {
        "PERIODIC": ql.Compounded,
        "CONTINUOUS": ql.Continuous,
    }

    dc_names = list(day_counts.keys())
    freq_names = list(frequencies.keys())
    bdc_names = list(bdcs.keys())
    comp_names = list(compoundings.keys())

    vectors = []
    for idx in range(count):
        dc_name = dc_names[idx % len(dc_names)]
        freq_name = freq_names[idx % len(freq_names)]
        bdc_name = bdc_names[(idx * 3) % len(bdc_names)]
        comp_name = comp_names[idx % len(comp_names)]

        ql_dc = day_counts[dc_name]
        ql_bdc = bdcs[bdc_name]
        ql_comp = compoundings[comp_name]

        face = rng.choice([100.0, 500.0, 1000.0, 2500.0])
        issue_year = rng.choice([2024, 2025])
        issue_month = rng.randint(1, 12)
        issue_day = rng.randint(1, 28)
        issue_date = dt.date(issue_year, issue_month, issue_day)

        tenor_years = rng.randint(2, 20)
        mat_day = rng.randint(1, 28) if freq_name != "ZERO" and rng.random() < 0.35 else issue_day
        maturity_date = dt.date(issue_year + tenor_years, issue_month, mat_day)

        total_days = (maturity_date - issue_date).days
        settle_offset = rng.randint(1, max(2, total_days - 40))
        settlement_date = issue_date + dt.timedelta(days=settle_offset)

        coupon_rate = 0.0 if freq_name == "ZERO" else round(rng.uniform(0.015, 0.105), 4)
        yield_rate = round(rng.uniform(-0.01, 0.12), 4)
        yield_freq_name = "ANNUAL" if freq_name == "ZERO" else freq_name
        ql_yfreq = frequencies[yield_freq_name]

        d_issue = to_ql_date(issue_date)
        d_mat = to_ql_date(maturity_date)
        d_settle = to_ql_date(settlement_date)

        if freq_name == "ZERO":
            bond = ql.ZeroCouponBond(0, calendar, face, d_mat, ql_bdc, 100.0, d_issue)
        else:
            sched = ql.Schedule(
                d_issue,
                d_mat,
                ql.Period(frequencies[freq_name]),
                calendar,
                ql.Unadjusted,
                ql.Unadjusted,
                ql.DateGeneration.Backward,
                False,
            )
            bond = ql.FixedRateBond(
                0,
                face,
                sched,
                [coupon_rate],
                ql_dc,
                ql_bdc,
                100.0,
                d_issue,
                calendar,
            )

        scale = face / 100.0
        clean = bond.cleanPrice(yield_rate, ql_dc, ql_comp, ql_yfreq, d_settle) * scale
        dirty = bond.dirtyPrice(yield_rate, ql_dc, ql_comp, ql_yfreq, d_settle) * scale
        accrued = bond.accruedAmount(d_settle) * scale
        ir = ql.InterestRate(yield_rate, ql_dc, ql_comp, ql_yfreq)
        mac = (
            round(ql.BondFunctions.duration(bond, ir, ql.Duration.Macaulay, d_settle), 12)
            if comp_name == "PERIODIC"
            else None
        )
        mod = round(ql.BondFunctions.duration(bond, ir, ql.Duration.Modified, d_settle), 12)
        conv = round(ql.BondFunctions.convexity(bond, ir, d_settle), 12)

        vectors.append({
            "id": f"OOS-{cal_id}-{idx:02d}",
            "calendarId": cal_id,
            "faceValue": face,
            "couponRate": coupon_rate,
            "issueDate": issue_date.isoformat(),
            "maturityDate": maturity_date.isoformat(),
            "settlementDate": settlement_date.isoformat(),
            "frequency": freq_name,
            "dayCount": dc_name,
            "bdc": bdc_name,
            "compounding": comp_name,
            "yieldFreq": yield_freq_name,
            "yieldRate": yield_rate,
            "cleanPrice": round(clean, 12),
            "dirtyPrice": round(dirty, 12),
            "accruedInterest": round(accrued, 12),
            "macaulayDuration": mac,
            "modifiedDuration": mod,
            "convexity": conv,
        })
    return vectors


def main() -> None:
    rng = random.Random(SEED)

    # Generate WEEKEND_ONLY cases before mutating ql.WeekendsOnly() with India holidays
    weekend_cal = ql.WeekendsOnly()
    vectors = generate_batch("WEEKEND_ONLY", weekend_cal, rng, NUM_CASES_PER_CALENDAR)

    india_json = json.loads(INDIA_CAL_PATH.read_text(encoding="utf-8"))
    india_cal = ql.WeekendsOnly()
    for iso in india_json["holidays"]:
        y, m, d = (int(p) for p in iso.split("-"))
        india_cal.addHoliday(ql.Date(d, m, y))
    vectors.extend(generate_batch("IN_SAMPLE", india_cal, rng, NUM_CASES_PER_CALENDAR))

    payload = {
        "seed": SEED,
        "quantlibVersion": ql.__version__,
        "vectors": vectors,
    }
    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUT_PATH.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")
    print(f"Generated {len(vectors)} out-of-sample vectors (seed={SEED}, QuantLib={ql.__version__})")


if __name__ == "__main__":
    main()
