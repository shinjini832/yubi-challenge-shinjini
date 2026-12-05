package com.bondengine.api;

import com.bondengine.api.dto.BatchPriceItemResult;
import com.bondengine.api.dto.BatchPriceRequest;
import com.bondengine.api.dto.BatchPriceResponse;
import com.bondengine.api.dto.CashFlowDto;
import com.bondengine.api.dto.DemandElasticityRequest;
import com.bondengine.api.dto.DemandElasticityResponse;
import com.bondengine.api.dto.DtoMapper;
import com.bondengine.api.dto.PriceRequest;
import com.bondengine.api.dto.PriceResponse;
import com.bondengine.api.dto.RiskRequest;
import com.bondengine.api.dto.RiskResponse;
import com.bondengine.api.dto.ScheduleRequest;
import com.bondengine.api.dto.ScheduleResponse;
import com.bondengine.api.dto.YieldRequest;
import com.bondengine.api.dto.YieldResponse;
import com.bondengine.api.dto.ZSpreadRequest;
import com.bondengine.api.dto.ZSpreadResponse;
import com.bondengine.common.BondEngineException;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import com.bondengine.curve.CurvePricingResult;
import com.bondengine.curve.CurvePricingService;
import com.bondengine.curve.ZeroCurve;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.elasticity.DemandBid;
import com.bondengine.elasticity.DemandElasticityConfig;
import com.bondengine.elasticity.DemandElasticityResult;
import com.bondengine.elasticity.ElasticityService;
import com.bondengine.elasticity.PriceYieldElasticity;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing deterministic bond pricing, yield solving, schedule generation,
 * risk analytics, curve/Z-spread pricing, and elasticity endpoints.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Bond Pricing Engine", description = "Deterministic fixed-income pricing, curves, risk, and elasticity API")
public class BondPricingController {

    private final ScheduleService scheduleService;
    private final PricingService pricingService;
    private final CurvePricingService curvePricingService;
    private final ElasticityService elasticityService;
    private final ApiProperties apiProperties;
    private final Validator validator;

    public BondPricingController(
            ScheduleService scheduleService,
            PricingService pricingService,
            CurvePricingService curvePricingService,
            ElasticityService elasticityService,
            ApiProperties apiProperties,
            Validator validator) {
        this.scheduleService = scheduleService;
        this.pricingService = pricingService;
        this.curvePricingService = curvePricingService;
        this.elasticityService = elasticityService;
        this.apiProperties = apiProperties;
        this.validator = validator;
    }

    /**
     * Prices a single bond using either a flat yield or a zero/discount curve.
     */
    @PostMapping("/price")
    @Operation(summary = "Price a bond by flat yield or zero/discount curve")
    public PriceResponse price(@Valid @RequestBody PriceRequest request) {
        return executeSinglePrice(request);
    }

    /**
     * Prices a batch of bond requests preserving input order and isolating per-item errors.
     */
    @PostMapping("/price/batch")
    @Operation(summary = "Price a batch of bonds with order preservation and per-item failure isolation")
    public BatchPriceResponse priceBatch(@Valid @RequestBody BatchPriceRequest request) {
        List<PriceRequest> requests = request.items();
        int maxBatch = apiProperties.getMaxBatchSize();
        if (requests.size() > maxBatch) {
            throw new BatchSizeExceededException(requests.size(), maxBatch);
        }

        List<BatchPriceItemResult> results = new ArrayList<>(requests.size());
        int successCount = 0;

        for (int i = 0; i < requests.size(); i++) {
            PriceRequest item = requests.get(i);
            String instrumentId = (item != null && item.termSheet() != null && item.termSheet().instrumentId() != null)
                    ? item.termSheet().instrumentId()
                    : "";

            if (item == null) {
                results.add(new BatchPriceItemResult(
                        i, instrumentId, false, null, "VALIDATION_ERROR", "Batch item must not be null"));
                continue;
            }

            Set<ConstraintViolation<PriceRequest>> violations = validator.validate(item);
            if (!violations.isEmpty()) {
                String msg = violations.stream()
                        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                        .sorted()
                        .collect(Collectors.joining("; "));
                results.add(new BatchPriceItemResult(
                        i, instrumentId, false, null, "VALIDATION_ERROR", msg));
                continue;
            }

            try {
                PriceResponse priced = executeSinglePrice(item);
                results.add(new BatchPriceItemResult(i, priced.instrumentId(), true, priced, null, null));
                successCount++;
            } catch (BondEngineException ex) {
                results.add(new BatchPriceItemResult(
                        i, instrumentId, false, null, ex.getErrorCode().name(), ex.getMessage()));
            } catch (IllegalArgumentException ex) {
                results.add(new BatchPriceItemResult(
                        i, instrumentId, false, null, "INVALID_ARGUMENT", ex.getMessage()));
            }
        }

        return new BatchPriceResponse(requests.size(), successCount, requests.size() - successCount, results);
    }

    /**
     * Solves yield-to-maturity from a target clean price.
     */
    @PostMapping("/yield")
    @Operation(summary = "Solve yield-to-maturity from a target clean price")
    public YieldResponse solveYield(@Valid @RequestBody YieldRequest request) {
        TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
        Bond bond = Bond.of(ts);
        LocalDate settle = DtoMapper.resolveSettlementDate(
                ts, request.settlementDate(), request.tradeDate(), pricingService);

        CompoundingType compounding = request.compounding() != null
                ? request.compounding()
                : ts.yieldCompounding();
        Frequency yieldFreq = request.yieldFrequency() != null
                ? request.yieldFrequency()
                : (ts.frequency() == Frequency.ZERO ? Frequency.ANNUAL : ts.frequency());

        Yield solved = pricingService.yield(bond, settle, request.cleanPrice(), compounding, yieldFreq);
        PricingResult repriced = pricingService.price(bond, settle, solved);

        return new YieldResponse(
                ts.instrumentId(),
                settle,
                request.cleanPrice(),
                repriced.accruedInterest(),
                repriced.dirtyPrice(),
                solved.rate(),
                solved.compounding(),
                solved.compoundingFrequency());
    }

    /**
     * Generates the deterministic cash-flow schedule for a term sheet.
     */
    @PostMapping("/schedule")
    @Operation(summary = "Generate deterministic cash-flow schedule")
    public ScheduleResponse schedule(@Valid @RequestBody ScheduleRequest request) {
        TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
        List<CashFlowDto> flows = scheduleService.generate(ts).stream()
                .map(DtoMapper::toCashFlowDto)
                .toList();
        return new ScheduleResponse(ts.instrumentId(), ts.faceValue(), ts.currency(), flows.size(), flows);
    }

    /**
     * Computes analytic durations, convexity, DV01, and price-yield elasticity.
     */
    @PostMapping("/risk")
    @Operation(summary = "Compute analytic bond risk measures and price-yield elasticity")
    public RiskResponse risk(@Valid @RequestBody RiskRequest request) {
        TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
        LocalDate settle = DtoMapper.resolveSettlementDate(
                ts, request.settlementDate(), request.tradeDate(), pricingService);
        Yield y = DtoMapper.toYield(request.yield(), ts);
        PricingResult result = pricingService.price(ts, settle, y);
        PriceYieldElasticity pye = elasticityService.priceYieldElasticity(result);

        return new RiskResponse(
                result.instrumentId(),
                result.settlementDate(),
                result.faceValue(),
                result.currency(),
                result.cleanPrice(),
                result.dirtyPrice(),
                result.accruedInterest(),
                result.yield(),
                result.macaulayDuration(),
                result.modifiedDuration(),
                result.convexity(),
                result.dv01(),
                pye.elasticity(),
                result.conventions());
    }

    /**
     * Solves Z-spread over a market zero/discount curve for an observed clean price.
     */
    @PostMapping("/curve/zspread")
    @Operation(summary = "Solve constant Z-spread over a zero/discount curve")
    public ZSpreadResponse zSpread(@Valid @RequestBody ZSpreadRequest request) {
        TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
        Bond bond = Bond.of(ts);
        LocalDate settle = DtoMapper.resolveSettlementDate(
                ts, request.settlementDate(), request.tradeDate(), pricingService);
        ZeroCurve curve = DtoMapper.toZeroCurve(request.curve());

        CompoundingType spreadComp = request.spreadCompounding() != null
                ? request.spreadCompounding()
                : curve.compounding();
        Frequency spreadFreq = request.spreadFrequency() != null
                ? request.spreadFrequency()
                : curve.compoundingFrequency();

        BigDecimal z = curvePricingService.zSpread(
                bond, settle, curve, request.cleanPrice(), spreadComp, spreadFreq);
        CurvePricingResult repriced = curvePricingService.priceWithZSpread(
                bond, settle, curve, z, spreadComp, spreadFreq);

        return new ZSpreadResponse(
                ts.instrumentId(),
                curve.valuationDate(),
                settle,
                request.cleanPrice(),
                repriced.dirtyPrice(),
                repriced.accruedInterest(),
                z,
                spreadComp,
                spreadFreq,
                curve.warnings());
    }

    /**
     * Fits empirical constant-elasticity demand curve and optionally suggests clearing price.
     */
    @PostMapping("/elasticity/demand")
    @Operation(summary = "Estimate empirical demand elasticity via OLS and optional clearing price")
    public DemandElasticityResponse demandElasticity(@Valid @RequestBody DemandElasticityRequest request) {
        List<DemandBid> bids = request.bids().stream()
                .map(DtoMapper::toDemandBid)
                .toList();
        DemandElasticityConfig config = DtoMapper.toElasticityConfig(request);

        DemandElasticityResult analysis;
        if (request.termSheet() != null) {
            TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
            LocalDate settle = DtoMapper.resolveSettlementDate(
                    ts, request.settlementDate(), null, pricingService);
            analysis = elasticityService.fitDemandCurve(ts, settle, bids, config);
        } else {
            analysis = elasticityService.fitDemandCurve(bids, config);
        }

        BigDecimal clearingPrice = null;
        if (request.targetQuantity() != null) {
            clearingPrice = elasticityService.suggestClearingPrice(analysis, request.targetQuantity());
        }

        return new DemandElasticityResponse(analysis, request.targetQuantity(), clearingPrice);
    }

    private PriceResponse executeSinglePrice(PriceRequest request) {
        boolean hasYield = request.yield() != null;
        boolean hasCurve = request.curve() != null;
        if (hasYield == hasCurve) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD,
                    "PriceRequest must supply exactly one of 'yield' or 'curve'");
        }

        TermSheet ts = DtoMapper.toTermSheet(request.termSheet());
        Bond bond = Bond.of(ts);
        LocalDate settle = DtoMapper.resolveSettlementDate(
                ts, request.settlementDate(), request.tradeDate(), pricingService);

        List<CashFlowDto> scheduleDtos = Boolean.TRUE.equals(request.includeSchedule())
                ? scheduleService.generate(bond).stream().map(DtoMapper::toCashFlowDto).toList()
                : null;

        if (hasYield) {
            Yield y = DtoMapper.toYield(request.yield(), ts);
            PricingResult result = pricingService.price(bond, settle, y);
            PriceYieldElasticity pye = elasticityService.priceYieldElasticity(result);
            return new PriceResponse(
                    result.instrumentId(),
                    "FLAT_YIELD",
                    result.settlementDate(),
                    result.faceValue(),
                    result.currency(),
                    result.cleanPrice(),
                    result.dirtyPrice(),
                    result.accruedInterest(),
                    result.yield(),
                    result.macaulayDuration(),
                    result.modifiedDuration(),
                    result.convexity(),
                    result.dv01(),
                    pye.elasticity(),
                    result.conventions(),
                    List.of(),
                    scheduleDtos);
        }

        ZeroCurve curve = DtoMapper.toZeroCurve(request.curve());
        CurvePricingResult curveResult = curvePricingService.price(ts, settle, curve);
        return new PriceResponse(
                curveResult.instrumentId(),
                "ZERO_CURVE",
                curveResult.settlementDate(),
                curveResult.faceValue(),
                curveResult.currency(),
                curveResult.cleanPrice(),
                curveResult.dirtyPrice(),
                curveResult.accruedInterest(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                curveResult.curveWarnings(),
                scheduleDtos);
    }
}
