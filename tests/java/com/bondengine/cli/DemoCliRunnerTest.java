package com.bondengine.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.bondengine.curve.CurvePricingService;
import com.bondengine.elasticity.ElasticityService;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class DemoCliRunnerTest {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private PricingService pricingService;

    @Autowired
    private CurvePricingService curvePricingService;

    @Autowired
    private ElasticityService elasticityService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void executesSampleDatasetAndWritesVerifiedResultsJson(@TempDir Path tempDir) throws Exception {
        Path outFile = tempDir.resolve("results.json");
        DemoCliRunner runner = new DemoCliRunner(
                scheduleService,
                pricingService,
                curvePricingService,
                elasticityService,
                objectMapper,
                "classpath:sample",
                outFile.toString());

        runner.run();
        assertThat(runner.getExitCode()).isZero();
        assertThat(Files.exists(outFile)).isTrue();

        JsonNode output = objectMapper.readTree(outFile.toFile());
        assertThat(output.get("totalBondsPriced").asInt()).isEqualTo(22);
        assertThat(output.get("totalCurvesEvaluated").asInt()).isEqualTo(2);
        assertThat(output.get("invariantFailures").asInt()).isZero();
        assertThat(output.get("allInvariantsPassed").asBoolean()).isTrue();
        assertThat(output.get("bonds").size()).isEqualTo(22);
        assertThat(output.get("curves").size()).isEqualTo(2);
        assertThat(output.get("elasticity").get("invariantsPassed").asBoolean()).isTrue();
    }
}
