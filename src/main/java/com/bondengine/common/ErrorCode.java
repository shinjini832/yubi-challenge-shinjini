package com.bondengine.common;

/**
 * Machine-readable error codes emitted by validation, calendar loading, pricing, and curve modules.
 */
public enum ErrorCode {
    MISSING_REQUIRED_FIELD,
    INVALID_FACE_VALUE,
    INVALID_COUPON_RATE,
    INVALID_DATE_RANGE,
    INVALID_FREQUENCY,
    INVALID_AMORTIZATION_SCHEDULE,
    INVALID_STUB_DATES,
    INVALID_EX_COUPON_DAYS,
    INVALID_SETTLEMENT_LAG,
    INVALID_MONEY,
    INVALID_YIELD,
    INVALID_CASH_FLOW,
    INVALID_CALENDAR,
    UNSUPPORTED_CONVENTION,
    YIELD_NOT_FOUND,
    INVALID_MARKET_DATA
}
