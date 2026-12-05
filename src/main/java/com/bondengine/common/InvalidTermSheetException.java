package com.bondengine.common;

/**
 * Thrown when a bond term sheet or domain value violates structural or financial invariants.
 */
public final class InvalidTermSheetException extends BondEngineException {

    /**
     * Creates an {@code InvalidTermSheetException}.
     *
     * @param errorCode machine-readable validation error code
     * @param message   detailed explanation of the violated invariant
     */
    public InvalidTermSheetException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
