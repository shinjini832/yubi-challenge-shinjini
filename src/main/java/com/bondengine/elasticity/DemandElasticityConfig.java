package com.bondengine.elasticity;

import com.bondengine.common.ElasticityException;
import com.bondengine.common.ErrorCode;

/**
 * Configuration and reliability thresholds for empirical demand-elasticity OLS fitting.
 *
 * @param minObservations      minimum required bid observations (must be {@code >= 3} for {@code df = n - 2 >= 1})
 * @param minRSquared          minimum acceptable coefficient of determination {@code R^2 in [0, 1]}
 * @param requireNegativeSlope whether non-negative demand slopes are flagged as unreliable
 */
public record DemandElasticityConfig(
        int minObservations,
        double minRSquared,
        boolean requireNegativeSlope) {

    /**
     * Default configuration requiring at least 3 points, {@code R^2 >= 0.50}, and negative elasticity.
     */
    public static final DemandElasticityConfig DEFAULT = new DemandElasticityConfig(3, 0.50, true);

    /**
     * Validates threshold bounds.
     */
    public DemandElasticityConfig {
        if (minObservations < 3) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "minObservations must be >= 3 so residual df >= 1, got: " + minObservations);
        }
        if (!Double.isFinite(minRSquared) || minRSquared < 0.0 || minRSquared > 1.0) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "minRSquared must lie in [0, 1], got: " + minRSquared);
        }
    }
}
