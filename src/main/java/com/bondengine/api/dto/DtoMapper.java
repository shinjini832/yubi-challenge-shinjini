package com.bondengine.api.dto;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import com.bondengine.curve.CurvePillar;
import com.bondengine.curve.MarketData;
import com.bondengine.curve.ZeroCurve;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.AmortizationStep;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.elasticity.DemandBid;
import com.bondengine.elasticity.DemandElasticityConfig;
import com.bondengine.pricing.PricingService;
import java.time.LocalDate;
import java.util.List;

/**
 * Pure mapping utilities converting validated REST/CLI DTOs into domain objects and back.
 */
public final class DtoMapper {

    private DtoMapper() {
    }

    /**
     * Converts a {@link TermSheetDto} into an immutable validated {@link TermSheet}.
     */
    public static TermSheet toTermSheet(TermSheetDto dto) {
        List<AmortizationStep> amortSteps = dto.amortizationSchedule() == null
                ? List.of()
                : dto.amortizationSchedule().stream()
                        .map(s -> new AmortizationStep(s.paymentDate(), s.principalAmount()))
                        .toList();

        return TermSheet.builder()
                .instrumentId(dto.instrumentId())
                .faceValue(dto.faceValue())
                .currency(dto.currency())
                .couponRate(dto.couponRate())
                .issueDate(dto.issueDate())
                .datedDate(dto.datedDate())
                .maturityDate(dto.maturityDate())
                .firstCouponDate(dto.firstCouponDate())
                .penultimateCouponDate(dto.penultimateCouponDate())
                .frequency(dto.frequency())
                .dayCount(dto.dayCount())
                .businessDayConvention(dto.businessDayConvention())
                .calendarId(dto.calendarId())
                .accrualRule(dto.accrualRule() != null ? dto.accrualRule() : AccrualRule.UNADJUSTED)
                .yieldCompounding(
                        dto.yieldCompounding() != null ? dto.yieldCompounding() : CompoundingType.PERIODIC)
                .settlementLagDays(dto.settlementLagDays() != null ? dto.settlementLagDays() : 0)
                .exCouponDays(dto.exCouponDays() != null ? dto.exCouponDays() : 0)
                .amortizationSchedule(amortSteps)
                .build();
    }

    /**
     * Converts a {@link YieldDto} into a validated {@link Yield} using term-sheet defaults when omitted.
     */
    public static Yield toYield(YieldDto dto, TermSheet ts) {
        CompoundingType compounding = dto.compounding() != null
                ? dto.compounding()
                : ts.yieldCompounding();
        Frequency freq = dto.compoundingFrequency() != null
                ? dto.compoundingFrequency()
                : (ts.frequency() == Frequency.ZERO ? Frequency.ANNUAL : ts.frequency());
        return new Yield(dto.rate(), compounding, freq);
    }

    /**
     * Resolves an explicit {@code settlementDate} or shifts {@code tradeDate} by {@code settlementLagDays}.
     */
    public static LocalDate resolveSettlementDate(
            TermSheet ts, LocalDate settlementDate, LocalDate tradeDate, PricingService pricingService) {
        if (settlementDate != null) {
            return settlementDate;
        }
        if (tradeDate != null) {
            return pricingService.resolveSettlementDate(ts, tradeDate);
        }
        throw new InvalidTermSheetException(
                ErrorCode.MISSING_REQUIRED_FIELD, "Either settlementDate or tradeDate must be provided");
    }

    /**
     * Converts {@link MarketDataDto} into a validated {@link ZeroCurve}.
     */
    public static ZeroCurve toZeroCurve(MarketDataDto dto) {
        List<CurvePillar> pillars = dto.pillars().stream()
                .map(p -> p.tenorYears() != null
                        ? CurvePillar.ofTenor(p.tenorYears().doubleValue(), p.value().doubleValue())
                        : CurvePillar.ofDate(p.pillarDate(), p.value().doubleValue()))
                .toList();

        MarketData md = MarketData.builder()
                .valuationDate(dto.valuationDate())
                .quoteDate(dto.quoteDate())
                .maxStaleDays(dto.maxStaleDays() != null ? dto.maxStaleDays() : 0)
                .dayCount(dto.dayCount())
                .quoteType(dto.quoteType())
                .compounding(dto.compounding())
                .compoundingFrequency(dto.compoundingFrequency())
                .interpolation(dto.interpolation())
                .extrapolation(dto.extrapolation())
                .rejectNonMonotonicDf(dto.rejectNonMonotonicDf() == null || dto.rejectNonMonotonicDf())
                .pillars(pillars)
                .build();
        return ZeroCurve.fromMarketData(md);
    }

    /**
     * Converts a {@link CashFlow} domain record into a {@link CashFlowDto}.
     */
    public static CashFlowDto toCashFlowDto(CashFlow cf) {
        return new CashFlowDto(
                cf.accrualStart(),
                cf.accrualEnd(),
                cf.paymentDate(),
                cf.interest(),
                cf.principal(),
                cf.totalAmount(),
                cf.outstandingNotional());
    }

    /**
     * Converts a {@link DemandBidDto} to {@link DemandBid}.
     */
    public static DemandBid toDemandBid(DemandBidDto dto) {
        return new DemandBid(dto.price(), dto.yield(), dto.quantity());
    }

    /**
     * Builds {@link DemandElasticityConfig} from optional request thresholds.
     */
    public static DemandElasticityConfig toElasticityConfig(DemandElasticityRequest req) {
        int minObs = req.minObservations() != null
                ? req.minObservations()
                : DemandElasticityConfig.DEFAULT.minObservations();
        double minR2 = req.minRSquared() != null
                ? req.minRSquared().doubleValue()
                : DemandElasticityConfig.DEFAULT.minRSquared();
        boolean reqNeg = req.requireNegativeSlope() != null
                ? req.requireNegativeSlope()
                : DemandElasticityConfig.DEFAULT.requireNegativeSlope();
        return new DemandElasticityConfig(minObs, minR2, reqNeg);
    }
}
