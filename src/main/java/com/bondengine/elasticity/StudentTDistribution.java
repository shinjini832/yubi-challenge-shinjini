package com.bondengine.elasticity;

/**
 * Deterministic Student's t critical-value calculator using {@link StrictMath}
 * and the regularized incomplete beta function.
 */
final class StudentTDistribution {

    private static final double[] LANCZOS_COEFFS = {
        676.5203681218851,
        -1259.1392167224028,
        771.32342877765313,
        -176.61502916214059,
        12.507343278686905,
        -0.13857109526572012,
        9.9843695780195716e-6,
        1.5056327351493116e-7
    };

    private StudentTDistribution() {
    }

    /**
     * Returns the two-tailed 95% Student-t critical value {@code t_{0.975, df}} for {@code df >= 1}.
     *
     * @param df residual degrees of freedom ({@code n - 2 >= 1})
     * @return critical value {@code > 1.9599}
     */
    static double twoTailed95CriticalValue(int df) {
        if (df < 1) {
            throw new IllegalArgumentException("Degrees of freedom must be >= 1, got: " + df);
        }
        double a = 0.5 * df;
        double b = 0.5;
        // Solve I_x(df/2, 1/2) = 0.05 for x in (0, 1) by bisection
        double lo = 0.0;
        double hi = 1.0;
        for (int i = 0; i < 64; i++) {
            double mid = 0.5 * (lo + hi);
            double cdf = regularizedBeta(mid, a, b);
            if (cdf < 0.05) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double x = 0.5 * (lo + hi);
        return StrictMath.sqrt(df * (1.0 - x) / x);
    }

    private static double regularizedBeta(double x, double a, double b) {
        if (x <= 0.0) {
            return 0.0;
        }
        if (x >= 1.0) {
            return 1.0;
        }
        double bt = StrictMath.exp(
                logGamma(a + b) - logGamma(a) - logGamma(b)
                        + a * StrictMath.log(x) + b * StrictMath.log(1.0 - x));
        if (x < (a + 1.0) / (a + b + 2.0)) {
            return bt * betaContinuedFraction(x, a, b) / a;
        }
        return 1.0 - bt * betaContinuedFraction(1.0 - x, b, a) / b;
    }

    private static double betaContinuedFraction(double x, double a, double b) {
        final int maxIter = 200;
        final double eps = 3.0e-14;
        final double fpMin = 1.0e-300;

        double qab = a + b;
        double qap = a + 1.0;
        double qam = a - 1.0;
        double c = 1.0;
        double d = 1.0 - qab * x / qap;
        if (StrictMath.abs(d) < fpMin) {
            d = fpMin;
        }
        d = 1.0 / d;
        double h = d;

        for (int m = 1; m <= maxIter; m++) {
            int m2 = 2 * m;
            double aa = m * (b - m) * x / ((qam + m2) * (a + m2));
            d = 1.0 + aa * d;
            if (StrictMath.abs(d) < fpMin) {
                d = fpMin;
            }
            c = 1.0 + aa / c;
            if (StrictMath.abs(c) < fpMin) {
                c = fpMin;
            }
            d = 1.0 / d;
            h *= d * c;

            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2));
            d = 1.0 + aa * d;
            if (StrictMath.abs(d) < fpMin) {
                d = fpMin;
            }
            c = 1.0 + aa / c;
            if (StrictMath.abs(c) < fpMin) {
                c = fpMin;
            }
            d = 1.0 / d;
            double del = d * c;
            h *= del;
            if (StrictMath.abs(del - 1.0) < eps) {
                break;
            }
        }
        return h;
    }

    private static double logGamma(double z) {
        if (z < 0.5) {
            return StrictMath.log(StrictMath.PI / StrictMath.sin(StrictMath.PI * z)) - logGamma(1.0 - z);
        }
        z -= 1.0;
        double x = 0.99999999999980993;
        for (int i = 0; i < LANCZOS_COEFFS.length; i++) {
            x += LANCZOS_COEFFS[i] / (z + i + 1.0);
        }
        double t = z + LANCZOS_COEFFS.length - 0.5;
        return 0.5 * StrictMath.log(2.0 * StrictMath.PI)
                + (z + 0.5) * StrictMath.log(t)
                - t
                + StrictMath.log(x);
    }
}
