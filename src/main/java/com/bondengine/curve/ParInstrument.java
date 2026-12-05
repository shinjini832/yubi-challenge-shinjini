package com.bondengine.curve;

import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Par-rate instrument specification used for bootstrapping a {@link ZeroCurve}.
 *
 * @param maturityDate instrument maturity date (strictly after valuation date)
 * @param parRate      annualized decimal par coupon/swap/deposit rate
 * @param frequency    coupon payment frequency ({@link Frequency#ZERO} for single-period deposits)
 * @param dayCount     day-count convention for coupon accruals and tenor measurement
 */
public record ParInstrument(
        LocalDate maturityDate,
        BigDecimal parRate,
        Frequency frequency,
        DayCountType dayCount) {

    /**
     * Validates par instrument fields.
     */
    public ParInstrument {
        if (maturityDate == null) {
            throw new InvalidMarketDataException("ParInstrument maturityDate must not be null");
        }
        if (parRate == null) {
            throw new InvalidMarketDataException("ParInstrument parRate must not be null");
        }
        if (frequency == null) {
            throw new InvalidMarketDataException("ParInstrument frequency must not be null");
        }
        if (dayCount == null) {
            throw new InvalidMarketDataException("ParInstrument dayCount must not be null");
        }
    }
}
