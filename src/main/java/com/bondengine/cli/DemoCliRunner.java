package com.bondengine.cli;

import com.bondengine.api.dto.DemandBidDto;
import com.bondengine.api.dto.DtoMapper;
import com.bondengine.api.dto.MarketDataDto;
import com.bondengine.api.dto.PriceRequest;
import com.bondengine.curve.CurvePricingResult;
import com.bondengine.curve.CurvePricingService;
import com.bondengine.curve.ZeroCurve;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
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
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Non-interactive CLI runner active under the {@code demo} Spring profile.
 * Reads sample JSON datasets from the classpath ({@code classpath:sample}) or an explicit directory,
 * prices all bonds, verifies invariants, prints a results table, writes
 * {@code target/demo-output/results.json}, and exits with code 0 (or non-zero on failure).
 */
@Component
@Profile("demo")
public class DemoCliRunner implements CommandLineRunner, ExitCodeGenerator {

    private final ScheduleService scheduleService;
    private final PricingService pricingService;
    private final CurvePricingService curvePricingService;
    private final ElasticityService elasticityService;
    private final ObjectMapper objectMapper;
    private final String sampleLocation;
    private final Path outputFile;

    private int exitCode = 0;

    public DemoCliRunner(
            ScheduleService scheduleService,
            PricingService pricingService,
            CurvePricingService curvePricingService,
            ElasticityService elasticityService,
            ObjectMapper objectMapper,
            @Value("${bondengine.demo.sample-dir:classpath:sample}") String sampleLocation,
            @Value("${bondengine.demo.output-file:target/demo-output/results.json}") String outputFile) {
        this.scheduleService = scheduleService;
        this.pricingService = pricingService;
        this.curvePricingService = curvePricingService;
        this.elasticityService = elasticityService;
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.sampleLocation = sampleLocation;
        this.outputFile = Path.of(outputFile);
    }

    @Override
    public void run(String... args) throws Exception {
        try {
            int failures = execute();
            this.exitCode = failures == 0 ? 0 : 1;
        } catch (Exception ex) {
            System.err.println("Demo execution failed: " + ex.getMessage());
            this.exitCode = 1;
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    /**
     * Executes the end-to-end sample pipeline and returns the number of invariant failures.
     *
     * @return count of invariant failures ({@code 0} on full success)
     * @throws Exception if sample files cannot be read or written
     */
    public int execute() throws Exception {
        List<PriceRequest> bondRequests;
        List<SampleCurveEntry> curveEntries;
        SampleElasticityInput elasticityInput;
        try (InputStream bondsIn = openSampleStream("bonds.json");
                InputStream curvesIn = openSampleStream("curves.json");
                InputStream bidsIn = openSampleStream("elasticity_bids.json")) {
            bondRequests = objectMapper.readValue(bondsIn, new TypeReference<>() {});
            curveEntries = objectMapper.readValue(curvesIn, new TypeReference<>() {});
            elasticityInput = objectMapper.readValue(bidsIn, SampleElasticityInput.class);
        }

        int invariantFailures = 0;
        List<Map<String, Object>> bondSummaries = new ArrayList<>();
        TermSheet benchmarkTermSheet = null;
        LocalDate benchmarkSettle = null;

        printTableHeader();
        for (PriceRequest req : bondRequests) {
            TermSheet ts = DtoMapper.toTermSheet(req.termSheet());
            Bond bond = Bond.of(ts);
            LocalDate settle = DtoMapper.resolveSettlementDate(
                    ts, req.settlementDate(), req.tradeDate(), pricingService);
            Yield y = DtoMapper.toYield(req.yield(), ts);

            if (benchmarkTermSheet == null) {
                benchmarkTermSheet = ts;
                benchmarkSettle = settle;
            }

            List<CashFlow> schedule = scheduleService.generate(bond);
            PricingResult priced = pricingService.price(bond, settle, y);
            Yield solvedYield = pricingService.yield(
                    bond, settle, priced.cleanPrice(), y.compounding(), y.compoundingFrequency());
            PriceYieldElasticity pye = elasticityService.priceYieldElasticity(priced);

            boolean invOk = checkBondInvariants(ts, schedule, priced, y, solvedYield);
            if (!invOk) {
                invariantFailures++;
            }

            printTableRow(priced, pye.elasticity(), invOk);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("instrumentId", priced.instrumentId());
            row.put("settlementDate", priced.settlementDate().toString());
            row.put("currency", priced.currency());
            row.put("faceValue", priced.faceValue());
            row.put("cleanPrice", priced.cleanPrice());
            row.put("dirtyPrice", priced.dirtyPrice());
            row.put("accruedInterest", priced.accruedInterest());
            row.put("yield", priced.yield());
            row.put("solvedYieldRoundTrip", solvedYield.rate());
            row.put("macaulayDuration", priced.macaulayDuration());
            row.put("modifiedDuration", priced.modifiedDuration());
            row.put("convexity", priced.convexity());
            row.put("dv01", priced.dv01());
            row.put("priceYieldElasticity", pye.elasticity());
            row.put("cashFlowCount", schedule.size());
            row.put("invariantsPassed", invOk);
            bondSummaries.add(row);
        }

        List<Map<String, Object>> curveSummaries = new ArrayList<>();
        for (SampleCurveEntry entry : curveEntries) {
            ZeroCurve curve = DtoMapper.toZeroCurve(entry.marketData);
            CurvePricingResult curvePriced = curvePricingService.price(
                    benchmarkTermSheet, benchmarkSettle, curve);
            BigDecimal zeroSpread = curvePricingService.zSpread(
                    benchmarkTermSheet, benchmarkSettle, curve, curvePriced.cleanPrice());
            boolean curveInvOk = curvePriced.cleanPrice().add(curvePriced.accruedInterest())
                    .equals(curvePriced.dirtyPrice())
                    && Math.abs(zeroSpread.doubleValue()) <= 1e-8;
            if (!curveInvOk) {
                invariantFailures++;
            }

            Map<String, Object> cRow = new LinkedHashMap<>();
            cRow.put("curveId", entry.curveId);
            cRow.put("benchmarkBond", benchmarkTermSheet.instrumentId());
            cRow.put("cleanPrice", curvePriced.cleanPrice());
            cRow.put("dirtyPrice", curvePriced.dirtyPrice());
            cRow.put("accruedInterest", curvePriced.accruedInterest());
            cRow.put("zSpreadAtCurvePrice", zeroSpread);
            cRow.put("invariantsPassed", curveInvOk);
            curveSummaries.add(cRow);
        }

        List<DemandBid> bids = elasticityInput.bids.stream()
                .map(DtoMapper::toDemandBid)
                .toList();
        DemandElasticityResult demandResult = elasticityService.fitDemandCurve(
                bids, DemandElasticityConfig.DEFAULT);
        BigDecimal clearingPrice = elasticityService.suggestClearingPrice(
                demandResult, elasticityInput.targetQuantity);
        boolean elastInvOk = demandResult.reliable() && clearingPrice.signum() > 0;
        if (!elastInvOk) {
            invariantFailures++;
        }

        Map<String, Object> elasticitySummary = new LinkedHashMap<>();
        elasticitySummary.put("issueId", elasticityInput.issueId);
        elasticitySummary.put("elasticity", demandResult.elasticity());
        elasticitySummary.put("rSquared", demandResult.rSquared());
        elasticitySummary.put("confidenceInterval95", List.of(
                demandResult.confidenceIntervalLower(), demandResult.confidenceIntervalUpper()));
        elasticitySummary.put("targetQuantity", elasticityInput.targetQuantity);
        elasticitySummary.put("suggestedClearingPrice", clearingPrice);
        elasticitySummary.put("revenueMaximizingPrice", demandResult.revenueMaximizingPrice());
        elasticitySummary.put("invariantsPassed", elastInvOk);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("totalBondsPriced", bondSummaries.size());
        output.put("totalCurvesEvaluated", curveSummaries.size());
        output.put("invariantFailures", invariantFailures);
        output.put("allInvariantsPassed", invariantFailures == 0);
        output.put("bonds", bondSummaries);
        output.put("curves", curveSummaries);
        output.put("elasticity", elasticitySummary);

        if (outputFile.getParent() != null) {
            Files.createDirectories(outputFile.getParent());
        }
        objectMapper.writeValue(outputFile.toFile(), output);

        System.out.println();
        System.out.printf(
                Locale.ROOT,
                "Processed %d bonds, %d curves, and demand elasticity book (%s, e=%s, R^2=%s, clear=%s). "
                        + "Invariant failures: %d. Output written to %s%n",
                bondSummaries.size(),
                curveSummaries.size(),
                elasticityInput.issueId,
                demandResult.elasticity().toPlainString(),
                demandResult.rSquared().toPlainString(),
                clearingPrice.toPlainString(),
                invariantFailures,
                outputFile);

        return invariantFailures;
    }

    private InputStream openSampleStream(String fileName) throws IOException {
        String loc = sampleLocation == null ? "classpath:sample" : sampleLocation.trim();
        if (loc.startsWith("classpath:")) {
            String base = loc.substring("classpath:".length());
            while (base.startsWith("/")) {
                base = base.substring(1);
            }
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            String resourcePath = base.isEmpty() ? fileName : base + "/" + fileName;
            InputStream cpStream = DemoCliRunner.class.getClassLoader().getResourceAsStream(resourcePath);
            if (cpStream == null) {
                throw new IOException("Sample resource not found on classpath: " + resourcePath);
            }
            return cpStream;
        }
        Path fsPath = Path.of(loc).resolve(fileName);
        if (Files.exists(fsPath)) {
            return Files.newInputStream(fsPath);
        }
        String fallbackCp = "sample/" + fileName;
        InputStream fallback = DemoCliRunner.class.getClassLoader().getResourceAsStream(fallbackCp);
        if (fallback != null) {
            return fallback;
        }
        throw new IOException("Sample file not found at path " + fsPath + " or classpath " + fallbackCp);
    }

    private static boolean checkBondInvariants(
            TermSheet ts,
            List<CashFlow> schedule,
            PricingResult priced,
            Yield inputYield,
            Yield solvedYield) {
        if (!priced.cleanPrice().add(priced.accruedInterest()).equals(priced.dirtyPrice())) {
            return false;
        }
        if (Math.abs(solvedYield.rate().doubleValue() - inputYield.rate().doubleValue()) > 1e-7) {
            return false;
        }
        BigDecimal principalSum = BigDecimal.ZERO;
        LocalDate prevDate = null;
        for (CashFlow cf : schedule) {
            if (prevDate != null && !cf.paymentDate().isAfter(prevDate)) {
                return false;
            }
            principalSum = principalSum.add(cf.principal());
            prevDate = cf.paymentDate();
        }
        return principalSum.compareTo(ts.faceValue()) == 0;
    }

    private static void printTableHeader() {
        System.out.println(
                "--------------------------------------------------------------------------------------------------------------");
        System.out.printf(
                Locale.ROOT,
                "%-28s %-10s %-3s %12s %12s %10s %9s %9s %9s %4s%n",
                "INSTRUMENT", "SETTLE", "CCY", "CLEAN", "DIRTY", "ACCRUED", "YIELD", "MOD_DUR", "DV01", "OK");
        System.out.println(
                "--------------------------------------------------------------------------------------------------------------");
    }

    private static void printTableRow(PricingResult r, BigDecimal elasticity, boolean ok) {
        System.out.printf(
                Locale.ROOT,
                "%-28s %-10s %-3s %12.4f %12.4f %10.4f %9.5f %9.4f %9.5f %4s%n",
                r.instrumentId(),
                r.settlementDate(),
                r.currency(),
                r.cleanPrice().doubleValue(),
                r.dirtyPrice().doubleValue(),
                r.accruedInterest().doubleValue(),
                r.yield().doubleValue(),
                r.modifiedDuration().doubleValue(),
                r.dv01().doubleValue(),
                ok ? "PASS" : "FAIL");
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static final class SampleCurveEntry {
        public String curveId;
        public MarketDataDto marketData;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static final class SampleElasticityInput {
        public String issueId;
        public BigDecimal targetQuantity;
        public List<DemandBidDto> bids;
    }
}
