#!/usr/bin/env python3
"""Offline golden vector generator using pinned QuantLib 1.38.

Generates test fixture files under tests/resources/golden/ for verifying Java engine
outputs against QuantLib without embedding any expected values in production code.
"""

from __future__ import annotations

import json
from pathlib import Path
import QuantLib as ql


REPO_ROOT = Path(__file__).resolve().parent.parent
GOLDEN_DIR = REPO_ROOT / "tests" / "resources" / "golden"
CALENDARS_DIR = REPO_ROOT / "src" / "main" / "resources" / "calendars"


def to_ql_date(iso: str) -> ql.Date:
    y, m, d = (int(part) for part in iso.split("-"))
    return ql.Date(d, m, y)


def to_iso(d: ql.Date) -> str:
    return f"{d.year():04d}-{d.month():02d}-{d.dayOfMonth():02d}"


def build_daycount_vectors() -> dict:
    conventions = {
        "THIRTY_360_US": ql.Thirty360(ql.Thirty360.USA),
        "THIRTY_E_360": ql.Thirty360(ql.Thirty360.EurobondBasis),
        "ACT_360": ql.Actual360(),
        "ACT_365_FIXED": ql.Actual365Fixed(),
        "ACT_ACT_ISDA": ql.ActualActual(ql.ActualActual.ISDA),
        "ACT_ACT_ICMA": ql.ActualActual(ql.ActualActual.ISMA),
    }

    # (start, end, refStart, refEnd, label)
    cases = [
        ("2023-02-28", "2023-03-31", "2023-02-28", "2023-08-28", "feb28_to_mar31_nonleap"),
        ("2024-02-29", "2024-03-31", "2024-02-29", "2024-08-29", "feb29_to_mar31_leap"),
        ("2024-02-29", "2025-02-28", "2024-02-29", "2025-02-28", "leap_feb29_to_feb28"),
        ("2023-02-28", "2024-02-29", "2023-02-28", "2024-02-29", "nonleap_feb28_to_leap_feb29"),
        ("2023-01-31", "2023-02-28", "2023-01-31", "2023-07-31", "jan31_to_feb28"),
        ("2024-01-31", "2024-02-29", "2024-01-31", "2024-07-31", "jan31_to_feb29"),
        ("2023-01-31", "2023-03-31", "2023-01-31", "2023-07-31", "jan31_to_mar31"),
        ("2023-04-30", "2023-05-31", "2023-04-30", "2023-10-30", "apr30_to_may31"),
        ("2023-05-31", "2023-06-30", "2023-05-31", "2023-11-30", "may31_to_jun30"),
        ("2023-05-30", "2023-08-31", "2023-05-30", "2023-11-30", "day30_to_day31"),
        ("2023-10-15", "2024-04-15", "2023-10-15", "2024-04-15", "cross_year_into_leap"),
        ("2024-01-01", "2025-01-01", "2024-01-01", "2025-01-01", "full_leap_year"),
        ("2023-07-01", "2026-07-01", "2023-07-01", "2024-07-01", "multi_year_spanning_leap"),
        ("2025-01-15", "2025-04-10", "2025-01-15", "2025-07-15", "accrued_subperiod"),
        ("2025-03-01", "2025-07-15", "2025-01-15", "2025-07-15", "short_first_stub"),
        ("2024-11-01", "2025-07-15", "2025-01-15", "2025-07-15", "long_first_stub_backwards"),
        ("2025-01-15", "2025-10-01", "2025-01-15", "2025-07-15", "long_last_stub_forward"),
        ("2025-06-15", "2025-06-15", "2025-01-15", "2025-07-15", "zero_days_same_date"),
        ("2025-07-15", "2025-01-15", "2025-01-15", "2025-07-15", "reversed_dates"),
    ]

    vectors = []
    for start, end, ref_start, ref_end, label in cases:
        d1 = to_ql_date(start)
        d2 = to_ql_date(end)
        r1 = to_ql_date(ref_start)
        r2 = to_ql_date(ref_end)
        for name, dc in conventions.items():
            vectors.append({
                "label": label,
                "convention": name,
                "start": start,
                "end": end,
                "refStart": ref_start,
                "refEnd": ref_end,
                "dayCount": dc.dayCount(d1, d2),
                "yearFraction": round(dc.yearFraction(d1, d2, r1, r2), 15),
            })

    return {
        "quantlibVersion": ql.__version__,
        "vectors": vectors,
    }


def build_business_day_vectors() -> dict:
    with (CALENDARS_DIR / "india-sample.json").open("r", encoding="utf-8") as fh:
        india_json = json.load(fh)

    bdc_map = {
        "FOLLOWING": ql.Following,
        "MODIFIED_FOLLOWING": ql.ModifiedFollowing,
        "PRECEDING": ql.Preceding,
        "UNADJUSTED": ql.Unadjusted,
    }

    dates = [
        ("2025-01-24", "friday_before_republic_day_weekend"),
        ("2025-01-25", "saturday_before_republic_day_sunday"),
        ("2025-01-26", "sunday_and_republic_day"),
        ("2025-05-31", "saturday_at_month_end"),
        ("2025-08-15", "friday_independence_day_holiday"),
        ("2025-11-30", "sunday_at_month_end"),
        ("2025-12-25", "thursday_christmas_holiday"),
        ("2026-01-31", "saturday_jan_month_end"),
        ("2026-02-28", "saturday_feb_nonleap_month_end"),
        ("2024-02-29", "thursday_leap_day_business_day"),
        ("2026-10-02", "friday_gandhi_jayanti_before_weekend"),
    ]

    # QuantLib WeekendsOnly shares a global added-holiday store across instances,
    # so evaluate WEEKEND_ONLY before adding IN_SAMPLE holidays.
    vectors = []
    weekend_cal = ql.WeekendsOnly()
    for iso, label in dates:
        d = to_ql_date(iso)
        for bdc_name, ql_bdc in bdc_map.items():
            adjusted = weekend_cal.adjust(d, ql_bdc)
            vectors.append({
                "calendarId": "WEEKEND_ONLY",
                "convention": bdc_name,
                "label": label,
                "inputDate": iso,
                "adjustedDate": to_iso(adjusted),
            })

    india_cal = ql.WeekendsOnly()
    for iso in india_json["holidays"]:
        india_cal.addHoliday(to_ql_date(iso))

    for iso, label in dates:
        d = to_ql_date(iso)
        for bdc_name, ql_bdc in bdc_map.items():
            adjusted = india_cal.adjust(d, ql_bdc)
            vectors.append({
                "calendarId": "IN_SAMPLE",
                "convention": bdc_name,
                "label": label,
                "inputDate": iso,
                "adjustedDate": to_iso(adjusted),
            })

    return {
        "quantlibVersion": ql.__version__,
        "vectors": vectors,
    }


def main() -> None:
    GOLDEN_DIR.mkdir(parents=True, exist_ok=True)
    dc_out = GOLDEN_DIR / "daycount_vectors.json"
    bdc_out = GOLDEN_DIR / "business_day_vectors.json"

    dc_data = build_daycount_vectors()
    bdc_data = build_business_day_vectors()

    dc_out.write_text(json.dumps(dc_data, indent=2) + "\n", encoding="utf-8")
    bdc_out.write_text(json.dumps(bdc_data, indent=2) + "\n", encoding="utf-8")

    print(
        f"Generated {len(dc_data['vectors'])} day-count vectors and "
        f"{len(bdc_data['vectors'])} business-day vectors using QuantLib {ql.__version__}"
    )


if __name__ == "__main__":
    main()
