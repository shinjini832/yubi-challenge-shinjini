package com.bondengine.domain;

/**
 * Controls whether coupon accrual period boundaries use unadjusted schedule dates
 * or business-day adjusted dates.
 */
public enum AccrualRule {
    UNADJUSTED,
    ADJUSTED
}
