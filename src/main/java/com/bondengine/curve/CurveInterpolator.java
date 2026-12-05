package com.bondengine.curve;

import com.bondengine.convention.CompoundingConvention;

/**
 * Package-private interpolation kernel for {@link ZeroCurve}.
 * All implementations are immutable, stateless/precomputed, thread-safe, and use {@link StrictMath}.
 */
interface CurveInterpolator {

    /**
     * Evaluates discount factor at {@code t > 0} within {@code [tenors[0], tenors[n-1]]}.
     */
    double discountFactor(
            double t,
            double[] tenors,
            double[] zeroRates,
            double[] discountFactors,
            CompoundingConvention compounding,
            int compoundingFreq);

    /**
     * Evaluates zero rate (in the curve's compounding convention) at {@code t > 0} within bounds.
     */
    double zeroRate(
            double t,
            double[] tenors,
            double[] zeroRates,
            double[] discountFactors,
            CompoundingConvention compounding,
            int compoundingFreq);

    static int findSegment(double t, double[] tenors) {
        int lo = 0;
        int hi = tenors.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tenors[mid] <= t) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return Math.max(0, Math.min(tenors.length - 2, lo - 1));
    }

    /**
     * Linear interpolation on zero rates.
     */
    final class LinearZeroRate implements CurveInterpolator {
        static final LinearZeroRate INSTANCE = new LinearZeroRate();

        private LinearZeroRate() {
        }

        @Override
        public double discountFactor(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            double r = zeroRate(t, tenors, zeroRates, discountFactors, compounding, compoundingFreq);
            return compounding.discountFactor(r, t, compoundingFreq);
        }

        @Override
        public double zeroRate(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            if (tenors.length == 1) {
                return zeroRates[0];
            }
            int i = findSegment(t, tenors);
            double w = (t - tenors[i]) / (tenors[i + 1] - tenors[i]);
            return zeroRates[i] + w * (zeroRates[i + 1] - zeroRates[i]);
        }
    }

    /**
     * Log-linear interpolation on discount factors (linear in {@code ln(DF)}).
     */
    final class LogLinearDf implements CurveInterpolator {
        static final LogLinearDf INSTANCE = new LogLinearDf();

        private LogLinearDf() {
        }

        @Override
        public double discountFactor(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            if (tenors.length == 1) {
                double logDf = StrictMath.log(discountFactors[0]) * (t / tenors[0]);
                return StrictMath.exp(logDf);
            }
            int i = findSegment(t, tenors);
            double w = (t - tenors[i]) / (tenors[i + 1] - tenors[i]);
            double lnDf0 = StrictMath.log(discountFactors[i]);
            double lnDf1 = StrictMath.log(discountFactors[i + 1]);
            return StrictMath.exp(lnDf0 + w * (lnDf1 - lnDf0));
        }

        @Override
        public double zeroRate(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            double df = discountFactor(t, tenors, zeroRates, discountFactors, compounding, compoundingFreq);
            return ZeroCurve.discountFactorToZeroRate(df, t, compounding.type(), compoundingFreq);
        }
    }

    /**
     * Fritsch-Carlson monotone piecewise cubic Hermite interpolation on zero rates.
     */
    final class MonotoneCubicZero implements CurveInterpolator {
        private final double[] tangents;

        MonotoneCubicZero(double[] tenors, double[] zeroRates) {
            this.tangents = computeTangents(tenors, zeroRates);
        }

        @Override
        public double discountFactor(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            double r = zeroRate(t, tenors, zeroRates, discountFactors, compounding, compoundingFreq);
            return compounding.discountFactor(r, t, compoundingFreq);
        }

        @Override
        public double zeroRate(
                double t,
                double[] tenors,
                double[] zeroRates,
                double[] discountFactors,
                CompoundingConvention compounding,
                int compoundingFreq) {
            int n = tenors.length;
            if (n == 1) {
                return zeroRates[0];
            }
            if (n == 2) {
                double w = (t - tenors[0]) / (tenors[1] - tenors[0]);
                return zeroRates[0] + w * (zeroRates[1] - zeroRates[0]);
            }
            int i = findSegment(t, tenors);
            double h = tenors[i + 1] - tenors[i];
            double s = (t - tenors[i]) / h;
            double s2 = s * s;
            double s3 = s2 * s;
            double h00 = 2.0 * s3 - 3.0 * s2 + 1.0;
            double h10 = s3 - 2.0 * s2 + s;
            double h01 = -2.0 * s3 + 3.0 * s2;
            double h11 = s3 - s2;
            return h00 * zeroRates[i]
                    + h10 * h * tangents[i]
                    + h01 * zeroRates[i + 1]
                    + h11 * h * tangents[i + 1];
        }

        private static double[] computeTangents(double[] x, double[] y) {
            int n = x.length;
            double[] m = new double[n];
            if (n <= 1) {
                return m;
            }
            if (n == 2) {
                double slope = (y[1] - y[0]) / (x[1] - x[0]);
                m[0] = slope;
                m[1] = slope;
                return m;
            }
            double[] secants = new double[n - 1];
            double[] dx = new double[n - 1];
            for (int i = 0; i < n - 1; i++) {
                dx[i] = x[i + 1] - x[i];
                secants[i] = (y[i + 1] - y[i]) / dx[i];
            }
            m[0] = secants[0];
            m[n - 1] = secants[n - 2];
            for (int i = 1; i < n - 1; i++) {
                if (secants[i - 1] * secants[i] <= 0.0) {
                    m[i] = 0.0;
                } else {
                    double w1 = 2.0 * dx[i] + dx[i - 1];
                    double w2 = dx[i] + 2.0 * dx[i - 1];
                    m[i] = (w1 + w2) / (w1 / secants[i - 1] + w2 / secants[i]);
                }
            }
            // Fritsch-Carlson overshoot clamp
            for (int i = 0; i < n - 1; i++) {
                if (secants[i] == 0.0) {
                    m[i] = 0.0;
                    m[i + 1] = 0.0;
                } else {
                    double alpha = m[i] / secants[i];
                    double beta = m[i + 1] / secants[i];
                    double sumSq = alpha * alpha + beta * beta;
                    if (sumSq > 9.0) {
                        double tau = 3.0 / StrictMath.sqrt(sumSq);
                        m[i] = tau * alpha * secants[i];
                        m[i + 1] = tau * beta * secants[i];
                    }
                }
            }
            return m;
        }
    }
}
