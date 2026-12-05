package com.bondengine.domain;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.NumericConstants;
import java.math.BigDecimal;
import java.util.Locale;

/**
 * Immutable monetary value with an explicit ISO currency code.
 *
 * @param amount   decimal monetary amount
 * @param currency 3-letter uppercase ISO currency code
 */
public record Money(BigDecimal amount, String currency) {

    /**
     * Validates and normalizes the monetary amount and currency code.
     */
    public Money {
        if (amount == null) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_MONEY, "Money amount must not be null");
        }
        if (currency == null || currency.isBlank()) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_MONEY, "Money currency must not be blank");
        }
        String normalized = currency.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_MONEY, "Currency must be a 3-letter ISO code: " + currency);
        }
        currency = normalized;
    }

    /**
     * Creates a zero {@link Money} instance in the given currency.
     *
     * @param currency 3-letter currency code
     * @return zero amount
     */
    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    /**
     * Adds another {@link Money} value of the same currency.
     *
     * @param other value to add
     * @return sum
     */
    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    /**
     * Subtracts another {@link Money} value of the same currency.
     *
     * @param other value to subtract
     * @return difference
     */
    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    /**
     * Returns a copy with {@link #amount} rounded using {@link NumericConstants#ROUNDING_MODE}.
     *
     * @param scale target non-negative scale
     * @return rounded money
     */
    public Money rounded(int scale) {
        return new Money(NumericConstants.roundOutput(amount, scale), currency);
    }

    private void requireSameCurrency(Money other) {
        if (other == null) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_MONEY, "Other Money must not be null");
        }
        if (!currency.equals(other.currency)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_MONEY,
                    "Currency mismatch: " + currency + " vs " + other.currency);
        }
    }
}
