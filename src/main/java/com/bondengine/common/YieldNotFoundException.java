package com.bondengine.common;

/**
 * Thrown when the yield or Z-spread solver cannot bracket or converge to a valid root
 * for the requested target price and bond cash flows.
 */
public final class YieldNotFoundException extends BondEngineException {

    /**
     * Creates a {@code YieldNotFoundException}.
     *
     * @param message diagnostic explanation
     */
    public YieldNotFoundException(String message) {
        super(ErrorCode.YIELD_NOT_FOUND, message);
    }
}
