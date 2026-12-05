package com.bondengine.common;

/**
 * Thrown when price/demand elasticity inputs are degenerate or the fitted demand curve fails reliability guards.
 */
public final class ElasticityException extends BondEngineException {

    /**
     * Creates an {@code ElasticityException}.
     *
     * @param errorCode machine-readable elasticity error code
     * @param message   diagnostic explanation
     */
    public ElasticityException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }
}
