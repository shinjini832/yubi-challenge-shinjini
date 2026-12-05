package com.bondengine.common;

import java.util.Objects;

/**
 * Base runtime exception for the bond pricing engine carrying a stable machine-readable {@link ErrorCode}.
 */
public abstract class BondEngineException extends RuntimeException {

    private final ErrorCode errorCode;

    /**
     * Creates a new engine exception.
     *
     * @param errorCode stable machine-readable error code
     * @param message   human-readable diagnostic message
     */
    protected BondEngineException(ErrorCode errorCode, String message) {
        super(Objects.requireNonNull(message, "message must not be null"));
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    /**
     * Creates a new engine exception with an underlying cause.
     *
     * @param errorCode stable machine-readable error code
     * @param message   human-readable diagnostic message
     * @param cause     underlying cause
     */
    protected BondEngineException(ErrorCode errorCode, String message, Throwable cause) {
        super(Objects.requireNonNull(message, "message must not be null"), cause);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    }

    /**
     * Returns the machine-readable error code associated with this failure.
     *
     * @return the error code
     */
    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
