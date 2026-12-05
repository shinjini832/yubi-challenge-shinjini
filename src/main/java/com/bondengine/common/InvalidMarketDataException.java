package com.bondengine.common;

/**
 * Thrown when market data or curve inputs fail validation (unsorted/duplicate tenors,
 * non-positive discount factors, non-monotonic discount factors when rejected, stale dates,
 * or disallowed extrapolation).
 */
public final class InvalidMarketDataException extends BondEngineException {

    /**
     * Creates an {@code InvalidMarketDataException}.
     *
     * @param message diagnostic explanation
     */
    public InvalidMarketDataException(String message) {
        super(ErrorCode.INVALID_MARKET_DATA, message);
    }
}
