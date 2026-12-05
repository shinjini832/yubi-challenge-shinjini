#!/usr/bin/env python3
"""Offline golden vector generator using pinned QuantLib 1.38.

Generates test fixture files under tests/resources/golden/ for verifying Java engine
outputs against QuantLib without embedding any expected values in production code.
"""

from __future__ import annotations

import json
from pathlib import Path
import QuantLib as ql


REPO_ROOT = Path(__file__).resolve().parent.parent.parent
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


def build_schedule_vectors(cal_id: str, calendar: ql.Calendar) -> list[dict]:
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
    }
    bdcs = {
        "FOLLOWING": ql.Following,
        "MODIFIED_FOLLOWING": ql.ModifiedFollowing,
        "PRECEDING": ql.Preceding,
        "UNADJUSTED": ql.Unadjusted,
    }

    specs = [
        {
            "label": "regular_semi_annual_icma",
            "faceValue": 1000.0,
            "couponRate": 0.0725,
            "issueDate": "2025-01-15",
            "maturityDate": "2027-01-15",
            "firstCouponDate": None,
            "penultimateCouponDate": None,
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "dateGen": ql.DateGeneration.Backward,
            "eom": False,
        },
        {
            "label": "short_first_stub_backward",
            "faceValue": 100.0,
            "couponRate": 0.06,
            "issueDate": "2025-03-01",
            "maturityDate": "2027-01-15",
            "firstCouponDate": None,
            "penultimateCouponDate": None,
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "FOLLOWING",
            "dateGen": ql.DateGeneration.Backward,
            "eom": False,
        },
        {
            "label": "long_first_stub_forward",
            "faceValue": 10000.0,
            "couponRate": 0.055,
            "issueDate": "2024-11-01",
            "maturityDate": "2026-07-15",
            "firstCouponDate": "2025-07-15",
            "penultimateCouponDate": None,
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "dateGen": ql.DateGeneration.Forward,
            "eom": False,
        },
        {
            "label": "short_last_stub_forward",
            "faceValue": 100.0,
            "couponRate": 0.048,
            "issueDate": "2025-01-15",
            "maturityDate": "2026-10-01",
            "firstCouponDate": "2025-07-15",
            "penultimateCouponDate": None,
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_365_FIXED",
            "bdc": "PRECEDING",
            "dateGen": ql.DateGeneration.Forward,
            "eom": False,
        },
        {
            "label": "quarterly_30_360_us",
            "faceValue": 5000.0,
            "couponRate": 0.08,
            "issueDate": "2025-01-31",
            "maturityDate": "2026-01-31",
            "firstCouponDate": None,
            "penultimateCouponDate": None,
            "frequency": "QUARTERLY",
            "dayCount": "THIRTY_360_US",
            "bdc": "MODIFIED_FOLLOWING",
            "dateGen": ql.DateGeneration.Backward,
            "eom": True,
        },
        {
            "label": "annual_isda_leap",
            "faceValue": 100.0,
            "couponRate": 0.05,
            "issueDate": "2023-10-15",
            "maturityDate": "2026-10-15",
            "firstCouponDate": None,
            "penultimateCouponDate": None,
            "frequency": "ANNUAL",
            "dayCount": "ACT_ACT_ISDA",
            "bdc": "UNADJUSTED",
            "dateGen": ql.DateGeneration.Backward,
            "eom": False,
        },
    ]

    vectors = []
    for spec in specs:
        d_issue = to_ql_date(spec["issueDate"])
        d_mat = to_ql_date(spec["maturityDate"])
        d_first = to_ql_date(spec["firstCouponDate"]) if spec["firstCouponDate"] else ql.Date()
        d_penult = to_ql_date(spec["penultimateCouponDate"]) if spec["penultimateCouponDate"] else ql.Date()

        ql_bdc = bdcs[spec["bdc"]]
        ql_freq = frequencies[spec["frequency"]]
        ql_dc = day_counts[spec["dayCount"]]

        # Unadjusted accrual schedule, business-day adjusted payment dates
        schedule = ql.Schedule(
            d_issue,
            d_mat,
            ql.Period(ql_freq),
            calendar,
            ql.Unadjusted,
            ql.Unadjusted,
            spec["dateGen"],
            spec["eom"],
            d_first,
            d_penult,
        )
        bond = ql.FixedRateBond(
            0,
            spec["faceValue"],
            schedule,
            [spec["couponRate"]],
            ql_dc,
            ql_bdc,
            100.0,
            d_issue,
            calendar,
        )

        flows = []
        for cf in bond.cashflows():
            coupon = ql.as_coupon(cf)
            if coupon is not None:
                flows.append({
                    "type": "COUPON",
                    "accrualStart": to_iso(coupon.accrualStartDate()),
                    "accrualEnd": to_iso(coupon.accrualEndDate()),
                    "paymentDate": to_iso(coupon.date()),
                    "amount": round(coupon.amount(), 10),
                })
            else:
                flows.append({
                    "type": "REDEMPTION",
                    "paymentDate": to_iso(cf.date()),
                    "amount": round(cf.amount(), 10),
                })

        vectors.append({
            **spec,
            "calendarId": cal_id,
            "cashFlows": flows,
        })
    return vectors


def build_pricing_vectors(cal_id: str, calendar: ql.Calendar) -> list[dict]:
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
    }
    bdcs = {
        "FOLLOWING": ql.Following,
        "MODIFIED_FOLLOWING": ql.ModifiedFollowing,
        "PRECEDING": ql.Preceding,
        "UNADJUSTED": ql.Unadjusted,
    }
    compoundings = {
        "PERIODIC": ql.Compounded,
        "SIMPLE": ql.Simple,
        "CONTINUOUS": ql.Continuous,
    }

    cases = [
        {
            "label": "par_on_coupon_date_semi_icma",
            "faceValue": 100.0,
            "couponRate": 0.07,
            "issueDate": "2025-01-15",
            "maturityDate": "2028-01-15",
            "firstCouponDate": None,
            "settlementDate": "2025-07-15",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.07,
        },
        {
            "label": "between_coupons_semi_icma",
            "faceValue": 1000.0,
            "couponRate": 0.0725,
            "issueDate": "2025-01-15",
            "maturityDate": "2030-01-15",
            "firstCouponDate": None,
            "settlementDate": "2025-04-10",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.068,
        },
        {
            "label": "thirty_360_us_discount",
            "faceValue": 100.0,
            "couponRate": 0.05,
            "issueDate": "2025-02-28",
            "maturityDate": "2029-02-28",
            "firstCouponDate": None,
            "settlementDate": "2025-05-15",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "THIRTY_360_US",
            "bdc": "UNADJUSTED",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.085,
        },
        {
            "label": "thirty_e_360_quarterly",
            "faceValue": 500.0,
            "couponRate": 0.06,
            "issueDate": "2025-01-31",
            "maturityDate": "2027-01-31",
            "firstCouponDate": None,
            "settlementDate": "2025-06-12",
            "frequency": "QUARTERLY",
            "dayCount": "THIRTY_E_360",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "QUARTERLY",
            "yieldRate": 0.045,
        },
        {
            "label": "act_360_monthly_negative_yield",
            "faceValue": 100.0,
            "couponRate": 0.03,
            "issueDate": "2025-01-15",
            "maturityDate": "2026-07-15",
            "firstCouponDate": None,
            "settlementDate": "2025-04-02",
            "frequency": "MONTHLY",
            "dayCount": "ACT_360",
            "bdc": "FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "MONTHLY",
            "yieldRate": -0.025,
        },
        {
            "label": "act_365_fixed_annual_continuous",
            "faceValue": 1000.0,
            "couponRate": 0.075,
            "issueDate": "2024-06-01",
            "maturityDate": "2029-06-01",
            "firstCouponDate": None,
            "settlementDate": "2025-09-10",
            "frequency": "ANNUAL",
            "dayCount": "ACT_365_FIXED",
            "bdc": "PRECEDING",
            "compounding": "CONTINUOUS",
            "yieldFreq": "ANNUAL",
            "yieldRate": 0.062,
        },
        {
            "label": "act_act_isda_leap_boundary",
            "faceValue": 100.0,
            "couponRate": 0.065,
            "issueDate": "2023-10-15",
            "maturityDate": "2027-10-15",
            "firstCouponDate": None,
            "settlementDate": "2024-02-01",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ISDA",
            "bdc": "UNADJUSTED",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.071,
        },
        {
            "label": "short_first_stub_icma",
            "faceValue": 100.0,
            "couponRate": 0.06,
            "issueDate": "2025-03-01",
            "maturityDate": "2028-01-15",
            "firstCouponDate": None,
            "settlementDate": "2025-05-05",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.055,
        },
        {
            "label": "long_first_stub_icma",
            "faceValue": 100.0,
            "couponRate": 0.07,
            "issueDate": "2024-11-01",
            "maturityDate": "2027-07-15",
            "firstCouponDate": "2025-07-15",
            "settlementDate": "2024-12-01",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_ACT_ICMA",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.065,
        },
        {
            "label": "final_coupon_period_single_flow",
            "faceValue": 100.0,
            "couponRate": 0.08,
            "issueDate": "2024-01-15",
            "maturityDate": "2026-01-15",
            "firstCouponDate": None,
            "settlementDate": "2025-09-01",
            "frequency": "SEMI_ANNUAL",
            "dayCount": "ACT_365_FIXED",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "SEMI_ANNUAL",
            "yieldRate": 0.05,
        },
        {
            "label": "zero_coupon_bond_annual",
            "faceValue": 1000.0,
            "couponRate": 0.0,
            "issueDate": "2025-01-15",
            "maturityDate": "2030-01-15",
            "firstCouponDate": None,
            "settlementDate": "2025-06-15",
            "frequency": "ZERO",
            "dayCount": "ACT_365_FIXED",
            "bdc": "MODIFIED_FOLLOWING",
            "compounding": "PERIODIC",
            "yieldFreq": "ANNUAL",
            "yieldRate": 0.064,
        },
    ]

    vectors = []
    for spec in cases:
        d_issue = to_ql_date(spec["issueDate"])
        d_mat = to_ql_date(spec["maturityDate"])
        d_settle = to_ql_date(spec["settlementDate"])
        ql_bdc = bdcs[spec["bdc"]]
        ql_dc = day_counts[spec["dayCount"]]
        ql_comp = compoundings[spec["compounding"]]
        ql_yfreq = frequencies[spec["yieldFreq"]]
        y = spec["yieldRate"]

        if spec["frequency"] == "ZERO":
            bond = ql.ZeroCouponBond(0, calendar, spec["faceValue"], d_mat, ql_bdc, 100.0, d_issue)
        else:
            ql_freq = frequencies[spec["frequency"]]
            d_first = to_ql_date(spec["firstCouponDate"]) if spec["firstCouponDate"] else ql.Date()
            date_gen = ql.DateGeneration.Forward if spec["firstCouponDate"] else ql.DateGeneration.Backward
            eom = (
                (d_issue.dayOfMonth() == ql.Date.endOfMonth(d_issue).dayOfMonth())
                and (d_mat.dayOfMonth() == ql.Date.endOfMonth(d_mat).dayOfMonth())
            )
            sched = ql.Schedule(
                d_issue,
                d_mat,
                ql.Period(ql_freq),
                calendar,
                ql.Unadjusted,
                ql.Unadjusted,
                date_gen,
                eom,
                d_first,
            )
            bond = ql.FixedRateBond(
                0,
                spec["faceValue"],
                sched,
                [spec["couponRate"]],
                ql_dc,
                ql_bdc,
                100.0,
                d_issue,
                calendar,
            )

        scale = spec["faceValue"] / 100.0
        clean = bond.cleanPrice(y, ql_dc, ql_comp, ql_yfreq, d_settle) * scale
        dirty = bond.dirtyPrice(y, ql_dc, ql_comp, ql_yfreq, d_settle) * scale
        accrued = bond.accruedAmount(d_settle) * scale
        ir = ql.InterestRate(y, ql_dc, ql_comp, ql_yfreq)
        mac = (
            round(ql.BondFunctions.duration(bond, ir, ql.Duration.Macaulay, d_settle), 12)
            if spec["compounding"] == "PERIODIC"
            else None
        )
        mod = round(ql.BondFunctions.duration(bond, ir, ql.Duration.Modified, d_settle), 12)
        conv = round(ql.BondFunctions.convexity(bond, ir, d_settle), 12)

        vectors.append({
            **spec,
            "calendarId": cal_id,
            "cleanPrice": round(clean, 12),
            "dirtyPrice": round(dirty, 12),
            "accruedInterest": round(accrued, 12),
            "macaulayDuration": mac,
            "modifiedDuration": mod,
            "convexity": conv,
        })
    return vectors


def build_curve_vectors() -> dict:
    cal = ql.WeekendsOnly()
    dc = ql.Actual365Fixed()
    val_date = ql.Date(10, 4, 2025)
    ql.Settings.instance().evaluationDate = val_date

    sched = ql.Schedule(
        ql.Date(15, 1, 2025),
        ql.Date(15, 1, 2030),
        ql.Period(ql.Semiannual),
        cal,
        ql.Unadjusted,
        ql.Unadjusted,
        ql.DateGeneration.Backward,
        False,
    )
    bond = ql.FixedRateBond(0, 100.0, sched, [0.07], dc, ql.ModifiedFollowing, 100.0, ql.Date(15, 1, 2025), cal)

    pillar_dates = [
        ql.Date(10, 10, 2025),
        ql.Date(10, 4, 2026),
        ql.Date(10, 4, 2028),
        ql.Date(10, 4, 2030),
    ]
    zero_rates = [0.050, 0.053, 0.059, 0.064]
    dates_with_t0 = [val_date] + pillar_dates
    rates_with_t0 = [zero_rates[0]] + zero_rates

    curve_linear = ql.ZeroCurve(dates_with_t0, rates_with_t0, dc, cal, ql.Linear(), ql.Continuous, ql.Annual)
    dfs_with_t0 = [1.0] + [curve_linear.discount(d) for d in pillar_dates]
    curve_loglinear = ql.DiscountCurve(dates_with_t0, dfs_with_t0, dc, cal)

    vectors = []
    for interp_name, curve_obj, quote_type in [
        ("LINEAR_ZERO_RATE", curve_linear, "ZERO_RATE"),
        ("LOG_LINEAR_DF", curve_loglinear, "DISCOUNT_FACTOR"),
    ]:
        yts = ql.YieldTermStructureHandle(curve_obj).currentLink()
        clean = ql.BondFunctions.cleanPrice(bond, yts, val_date)
        dirty = ql.BondFunctions.dirtyPrice(bond, yts, val_date)
        accrued = bond.accruedAmount(val_date)
        market_clean = round(clean - 3.25, 6)
        z_cont = ql.BondFunctions.zSpread(bond, market_clean, yts, dc, ql.Continuous, ql.Annual, val_date)
        z_semi = ql.BondFunctions.zSpread(bond, market_clean, yts, dc, ql.Compounded, ql.Semiannual, val_date)

        vectors.append({
            "interpolation": interp_name,
            "quoteType": quote_type,
            "valuationDate": to_iso(val_date),
            "settlementDate": to_iso(val_date),
            "pillarDates": [to_iso(d) for d in pillar_dates],
            "zeroRates": zero_rates,
            "discountFactors": dfs_with_t0[1:],
            "cleanPrice": round(clean, 12),
            "dirtyPrice": round(dirty, 12),
            "accruedInterest": round(accrued, 12),
            "marketCleanPrice": market_clean,
            "zSpreadContinuous": round(z_cont, 12),
            "zSpreadSemiAnnual": round(z_semi, 12),
        })

    return {
        "quantlibVersion": ql.__version__,
        "vectors": vectors,
    }


def main() -> None:
    GOLDEN_DIR.mkdir(parents=True, exist_ok=True)
    dc_out = GOLDEN_DIR / "daycount_vectors.json"
    bdc_out = GOLDEN_DIR / "business_day_vectors.json"
    sched_out = GOLDEN_DIR / "schedule_vectors.json"
    price_out = GOLDEN_DIR / "pricing_vectors.json"
    curve_out = GOLDEN_DIR / "curve_vectors.json"

    dc_data = build_daycount_vectors()

    # Generate WEEKEND_ONLY schedules and pricing BEFORE mutating ql.WeekendsOnly() with India holidays.
    weekend_cal = ql.WeekendsOnly()
    schedule_vectors = build_schedule_vectors("WEEKEND_ONLY", weekend_cal)
    pricing_vectors = build_pricing_vectors("WEEKEND_ONLY", weekend_cal)
    curve_data = build_curve_vectors()

    bdc_data = build_business_day_vectors()

    with (CALENDARS_DIR / "india-sample.json").open("r", encoding="utf-8") as fh:
        india_json = json.load(fh)
    india_cal = ql.WeekendsOnly()
    for iso in india_json["holidays"]:
        india_cal.addHoliday(to_ql_date(iso))
    schedule_vectors.extend(build_schedule_vectors("IN_SAMPLE", india_cal))
    pricing_vectors.extend(build_pricing_vectors("IN_SAMPLE", india_cal))

    sched_data = {
        "quantlibVersion": ql.__version__,
        "vectors": schedule_vectors,
    }
    price_data = {
        "quantlibVersion": ql.__version__,
        "vectors": pricing_vectors,
    }

    dc_out.write_text(json.dumps(dc_data, indent=2) + "\n", encoding="utf-8")
    bdc_out.write_text(json.dumps(bdc_data, indent=2) + "\n", encoding="utf-8")
    sched_out.write_text(json.dumps(sched_data, indent=2) + "\n", encoding="utf-8")
    price_out.write_text(json.dumps(price_data, indent=2) + "\n", encoding="utf-8")
    curve_out.write_text(json.dumps(curve_data, indent=2) + "\n", encoding="utf-8")

    print(
        f"Generated {len(dc_data['vectors'])} day-count vectors, "
        f"{len(bdc_data['vectors'])} business-day vectors, "
        f"{len(sched_data['vectors'])} schedule vectors, "
        f"{len(price_data['vectors'])} pricing vectors, and "
        f"{len(curve_data['vectors'])} curve vectors using QuantLib {ql.__version__}"
    )


if __name__ == "__main__":
    main()
