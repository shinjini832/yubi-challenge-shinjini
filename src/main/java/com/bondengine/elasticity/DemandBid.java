package com.bondengine.elasticity;

import com.bondengine.common.ElasticityException;
import com.bondengine.common.ErrorCode;
import java.math.BigDecimal;

/**
 * Single investor order or bid observation for empirical demand elasticity estimation.
 * Supply either a strictly positive {@code price} or a {@code yield} (to be converted via a bond term sheet).
 *
 * @param price    clean or dirty bid price ({@code > 0} when provided directly)
 * @param yield    optional bid yield (annualized decimal) when {@code price} is {@code null}
 * @param quantity bid quantity / notional demanded ({@code > 0})
 */
public record DemandBid(BigDecimal price, BigDecimal yield, BigDecimal quantity) {

    /**
     * Validates that quantity is strictly positive and at least one of {@code price} or {@code yield} is supplied.
     */
    public DemandBid {
        if (quantity == null || quantity.signum() <= 0) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "Bid quantity must be > 0, got: " + quantity);
        }
        if (price == null && yield == null) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "DemandBid must specify either price or yield");
        }
        if (price != null && price.signum() <= 0) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "Bid price must be > 0, got: " + price);
        }
    }

    /**
     * Creates a price-quoted demand bid.
     *
     * @param price    strictly positive price
     * @param quantity strictly positive quantity
     * @return bid record
     */
    public static DemandBid ofPrice(BigDecimal price, BigDecimal quantity) {
        return new DemandBid(price, null, quantity);
    }

    /**
     * Creates a yield-quoted demand bid.
     *
     * @param yield    annualized decimal yield
     * @param quantity strictly positive quantity
     * @return bid record
     */
    public static DemandBid ofYield(BigDecimal yield, BigDecimal quantity) {
        return new DemandBid(null, yield, quantity);
    }
}
