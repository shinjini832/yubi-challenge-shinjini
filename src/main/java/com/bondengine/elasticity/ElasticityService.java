package com.bondengine.elasticity;

import com.bondengine.common.ElasticityException;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.NumericConstants;
import com.bondengine.domain.TermSheet;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Isolated service for analytic price-yield elasticity and empirical OLS demand elasticity estimation.
 * Core pricing paths do not depend on this module.
 */
@Service
public class ElasticityService {

    private final PricingService pricingService;

    /**
     * Creates an {@link ElasticityService} with a {@link PricingService} for converting
     * yield-quoted demand bids into prices when a term sheet is provided.
     *
     * @param pricingService core pricing service (nullable only if only price-quoted bids are used)
     */
    @Autowired
    public ElasticityService(PricingService pricingService) {
        this.pricingService = pricingService;
    }

    /**
     * Computes analytic price-yield elasticity {@code E = -ModifiedDuration * y} from a {@link PricingResult}.
     *
     * @param pricingResult pricing result
     * @return price-yield elasticity summary
     */
    public PriceYieldElasticity priceYieldElasticity(PricingResult pricingResult) {
        Objects.requireNonNull(pricingResult, "pricingResult must not be null");
        return priceYieldElasticity(pricingResult.modifiedDuration(), pricingResult.yield());
    }

    /**
     * Computes analytic price-yield elasticity {@code E = -ModifiedDuration * y}.
     *
     * @param modifiedDuration modified duration in years
     * @param yieldRate        annualized decimal yield
     * @return price-yield elasticity summary
     */
    public PriceYieldElasticity priceYieldElasticity(BigDecimal modifiedDuration, BigDecimal yieldRate) {
        Objects.requireNonNull(modifiedDuration, "modifiedDuration must not be null");
        Objects.requireNonNull(yieldRate, "yieldRate must not be null");
        BigDecimal elasticity = NumericConstants.roundOutput(modifiedDuration.multiply(yieldRate).negate());
        return new PriceYieldElasticity(elasticity, modifiedDuration, yieldRate);
    }

    /**
     * Fits a constant-elasticity demand curve {@code ln(Q) = a + e * ln(P)} by OLS
     * using default reliability configuration.
     *
     * @param bids price-quoted investor bids
     * @return fitted elasticity, diagnostics, arc elasticities, and revenue-maximizing price
     */
    public DemandElasticityResult fitDemandCurve(List<DemandBid> bids) {
        return fitDemandCurve(bids, DemandElasticityConfig.DEFAULT);
    }

    /**
     * Fits a constant-elasticity demand curve {@code ln(Q) = a + e * ln(P)} by OLS.
     *
     * @param bids   price-quoted investor bids
     * @param config reliability thresholds
     * @return fitted elasticity and diagnostics
     */
    public DemandElasticityResult fitDemandCurve(List<DemandBid> bids, DemandElasticityConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        if (bids == null || bids.size() < config.minObservations()) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "At least " + config.minObservations() + " bid observations are required, got: "
                            + (bids == null ? 0 : bids.size()));
        }

        List<PriceQuantity> points = new ArrayList<>(bids.size());
        for (DemandBid bid : bids) {
            if (bid == null) {
                throw new ElasticityException(ErrorCode.INVALID_ELASTICITY_INPUT, "Bid entry must not be null");
            }
            if (bid.price() == null) {
                throw new ElasticityException(
                        ErrorCode.INVALID_ELASTICITY_INPUT,
                        "Yield-quoted bid requires a TermSheet and settlementDate to resolve price");
            }
            double p = bid.price().doubleValue();
            double q = bid.quantity().doubleValue();
            if (!Double.isFinite(p) || p <= 0.0 || !Double.isFinite(q) || q <= 0.0) {
                throw new ElasticityException(
                        ErrorCode.INVALID_ELASTICITY_INPUT,
                        "Price and quantity must be finite and > 0");
            }
            points.add(new PriceQuantity(bid.price(), bid.quantity(), p, q));
        }
        return fitPoints(points, config);
    }

    /**
     * Fits a constant-elasticity demand curve from price- or yield-quoted bids for a specific bond.
     * Yield-quoted bids are converted to dirty prices via {@link PricingService}.
     *
     * @param termSheet      bond term sheet used to convert yield-quoted bids
     * @param settlementDate settlement date
     * @param bids           investor bids (price- or yield-quoted)
     * @param config         reliability thresholds
     * @return fitted elasticity and diagnostics
     */
    public DemandElasticityResult fitDemandCurve(
            TermSheet termSheet,
            LocalDate settlementDate,
            List<DemandBid> bids,
            DemandElasticityConfig config) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        Objects.requireNonNull(settlementDate, "settlementDate must not be null");
        Objects.requireNonNull(config, "config must not be null");
        if (bids == null || bids.size() < config.minObservations()) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "At least " + config.minObservations() + " bid observations are required, got: "
                            + (bids == null ? 0 : bids.size()));
        }

        List<PriceQuantity> points = new ArrayList<>(bids.size());
        for (DemandBid bid : bids) {
            if (bid == null) {
                throw new ElasticityException(ErrorCode.INVALID_ELASTICITY_INPUT, "Bid entry must not be null");
            }
            BigDecimal resolvedPrice = bid.price();
            if (resolvedPrice == null) {
                if (pricingService == null) {
                    throw new IllegalStateException("PricingService is required to resolve yield-quoted bids");
                }
                resolvedPrice = pricingService.price(termSheet, settlementDate, bid.yield()).dirtyPrice();
            }
            double p = resolvedPrice.doubleValue();
            double q = bid.quantity().doubleValue();
            if (!Double.isFinite(p) || p <= 0.0 || !Double.isFinite(q) || q <= 0.0) {
                throw new ElasticityException(
                        ErrorCode.INVALID_ELASTICITY_INPUT,
                        "Resolved price and quantity must be finite and > 0");
            }
            points.add(new PriceQuantity(resolvedPrice, bid.quantity(), p, q));
        }
        return fitPoints(points, config);
    }

    /**
     * Solves the fitted constant-elasticity demand curve {@code ln(Q) = a + e * ln(P)}
     * for the clearing price meeting {@code targetQuantity}.
     *
     * @param fit            fitted demand result
     * @param targetQuantity target issue quantity ({@code > 0})
     * @return suggested clearing price
     * @throws ElasticityException if the fit is unreliable or {@code targetQuantity <= 0}
     */
    public BigDecimal suggestClearingPrice(DemandElasticityResult fit, BigDecimal targetQuantity) {
        Objects.requireNonNull(fit, "fit must not be null");
        if (targetQuantity == null || targetQuantity.signum() <= 0) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "targetQuantity must be > 0, got: " + targetQuantity);
        }
        if (!fit.reliable()) {
            throw new ElasticityException(
                    ErrorCode.UNRELIABLE_ELASTICITY_FIT,
                    "Cannot suggest clearing price from unreliable demand fit: " + fit.unreliableReason());
        }
        double e = fit.elasticity().doubleValue();
        double a = fit.intercept().doubleValue();
        double lnQ = StrictMath.log(targetQuantity.doubleValue());
        double lnP = (lnQ - a) / e;
        double price = StrictMath.exp(lnP);
        if (!Double.isFinite(price) || price <= 0.0) {
            throw new ElasticityException(
                    ErrorCode.UNRELIABLE_ELASTICITY_FIT,
                    "Solved clearing price is non-finite or non-positive: " + price);
        }
        return NumericConstants.toOutputDecimal(price);
    }

    private static DemandElasticityResult fitPoints(List<PriceQuantity> rawPoints, DemandElasticityConfig config) {
        List<PriceQuantity> sorted = new ArrayList<>(rawPoints);
        sorted.sort(Comparator
                .comparingDouble(PriceQuantity::p)
                .thenComparingDouble(PriceQuantity::q));

        int n = sorted.size();
        double[] x = new double[n];
        double[] y = new double[n];
        double sumX = 0.0;
        double sumY = 0.0;

        for (int i = 0; i < n; i++) {
            x[i] = StrictMath.log(sorted.get(i).p());
            y[i] = StrictMath.log(sorted.get(i).q());
            sumX += x[i];
            sumY += y[i];
        }

        double meanX = sumX / n;
        double meanY = sumY / n;

        double sxx = 0.0;
        double sxy = 0.0;
        double syy = 0.0;
        for (int i = 0; i < n; i++) {
            double dx = x[i] - meanX;
            double dy = y[i] - meanY;
            sxx += dx * dx;
            sxy += dx * dy;
            syy += dy * dy;
        }

        if (sxx <= 1e-15) {
            throw new ElasticityException(
                    ErrorCode.INVALID_ELASTICITY_INPUT,
                    "Degenerate bid input: all bid prices are identical (zero price variance)");
        }

        double slope = sxy / sxx;
        double intercept = meanY - slope * meanX;

        double sse = 0.0;
        for (int i = 0; i < n; i++) {
            double residual = y[i] - (intercept + slope * x[i]);
            sse += residual * residual;
        }

        double rSquared = syy <= 1e-15 ? 1.0 : Math.max(0.0, 1.0 - (sse / syy));
        int df = n - 2;
        double se = StrictMath.sqrt((sse / df) / sxx);
        double tCrit = StudentTDistribution.twoTailed95CriticalValue(df);
        double ciLow = slope - tCrit * se;
        double ciHigh = slope + tCrit * se;

        List<ArcElasticityPoint> arcs = computeArcElasticities(sorted);

        String unreliableReason = null;
        boolean reliable = true;
        if (config.requireNegativeSlope() && slope >= 0.0) {
            reliable = false;
            unreliableReason = "Non-negative elasticity slope ("
                    + NumericConstants.toOutputDecimal(slope) + ") violates downward-sloping demand";
        } else if (rSquared < config.minRSquared()) {
            reliable = false;
            unreliableReason = "R^2 (" + NumericConstants.toOutputDecimal(rSquared)
                    + ") is below minimum threshold (" + config.minRSquared() + ")";
        }

        RevenueEstimate rev = estimateRevenueMaximizingPrice(sorted, arcs, slope, reliable);

        return new DemandElasticityResult(
                NumericConstants.toOutputDecimal(slope),
                NumericConstants.toOutputDecimal(intercept),
                NumericConstants.toOutputDecimal(se),
                NumericConstants.toOutputDecimal(ciLow),
                NumericConstants.toOutputDecimal(ciHigh),
                NumericConstants.toOutputDecimal(rSquared),
                n,
                reliable,
                unreliableReason,
                List.copyOf(arcs),
                rev.price(),
                rev.note());
    }

    private static List<ArcElasticityPoint> computeArcElasticities(List<PriceQuantity> sorted) {
        List<ArcElasticityPoint> arcs = new ArrayList<>(Math.max(0, sorted.size() - 1));
        for (int i = 0; i < sorted.size() - 1; i++) {
            PriceQuantity low = sorted.get(i);
            PriceQuantity high = sorted.get(i + 1);
            if (StrictMath.abs(high.p() - low.p()) <= 1e-15) {
                continue;
            }
            double pctQ = (high.q() - low.q()) / (0.5 * (high.q() + low.q()));
            double pctP = (high.p() - low.p()) / (0.5 * (high.p() + low.p()));
            double arc = pctQ / pctP;
            arcs.add(new ArcElasticityPoint(
                    low.price(),
                    high.price(),
                    low.quantity(),
                    high.quantity(),
                    NumericConstants.toOutputDecimal(arc)));
        }
        return arcs;
    }

    private static RevenueEstimate estimateRevenueMaximizingPrice(
            List<PriceQuantity> sorted,
            List<ArcElasticityPoint> arcs,
            double olsElasticity,
            boolean reliable) {
        if (!reliable) {
            return new RevenueEstimate(null, "Revenue maximization omitted because demand fit is unreliable");
        }

        // Check if observed arc elasticities cross -1 (inelastic -> elastic), giving a direct unit-elasticity point.
        for (int i = 0; i < arcs.size() - 1; i++) {
            double e1 = arcs.get(i).arcElasticity().doubleValue();
            double e2 = arcs.get(i + 1).arcElasticity().doubleValue();
            if ((e1 >= -1.0 && e2 <= -1.0) || (e1 <= -1.0 && e2 >= -1.0)) {
                double p1 = 0.5 * (arcs.get(i).priceLow().doubleValue() + arcs.get(i).priceHigh().doubleValue());
                double p2 = 0.5 * (arcs.get(i + 1).priceLow().doubleValue() + arcs.get(i + 1).priceHigh().doubleValue());
                double weight = StrictMath.abs(e2 - e1) <= 1e-15 ? 0.5 : (-1.0 - e1) / (e2 - e1);
                double crossingPrice = p1 + weight * (p2 - p1);
                return new RevenueEstimate(
                        NumericConstants.toOutputDecimal(crossingPrice),
                        "Interpolated price where observed arc elasticity crosses -1");
            }
        }

        // Under constant-elasticity Q = A * P^e, revenue R(P) = A * P^(1+e) is monotone on [P_min, P_max].
        double minP = sorted.get(0).p();
        double maxP = sorted.get(sorted.size() - 1).p();
        if (StrictMath.abs(olsElasticity + 1.0) <= 1e-6) {
            double geomMid = StrictMath.sqrt(minP * maxP);
            return new RevenueEstimate(
                    NumericConstants.toOutputDecimal(geomMid),
                    "Constant elasticity is approximately -1 (unit elastic); revenue is invariant across observed range");
        }
        if (olsElasticity < -1.0) {
            return new RevenueEstimate(
                    NumericConstants.toOutputDecimal(minP),
                    "Elastic regime (e < -1): revenue increases as price decreases within observed range [P_min, P_max]");
        }
        return new RevenueEstimate(
                NumericConstants.toOutputDecimal(maxP),
                "Inelastic regime (-1 < e < 0): revenue increases as price rises within observed range [P_min, P_max]");
    }

    private record PriceQuantity(BigDecimal price, BigDecimal quantity, double p, double q) {
    }

    private record RevenueEstimate(BigDecimal price, String note) {
    }
}
