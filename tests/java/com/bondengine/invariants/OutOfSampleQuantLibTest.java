package com.bondengine.invariants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class OutOfSampleQuantLibTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void matches60IndependentSeedQuantLibOutOfSampleVectorsWithin1e8() throws IOException {
        PricingService pricingService = new PricingService(new ScheduleService());

        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/out_of_sample_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            assertThat(root.get("seed").asLong()).isEqualTo(20260719L);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors.size()).isEqualTo(60);

            for (JsonNode entry : vectors) {
                String id = entry.get("id").asText();
                BigDecimal face = new BigDecimal(entry.get("faceValue").asText());
                TermSheet ts = TermSheet.builder()
                        .instrumentId(id)
                        .faceValue(face)
                        .currency("USD")
                        .couponRate(new BigDecimal(entry.get("couponRate").asText()))
                        .issueDate(LocalDate.parse(entry.get("issueDate").asText()))
                        .maturityDate(LocalDate.parse(entry.get("maturityDate").asText()))
                        .frequency(Frequency.valueOf(entry.get("frequency").asText()))
                        .dayCount(DayCountType.valueOf(entry.get("dayCount").asText()))
                        .businessDayConvention(BusinessDayConventionType.valueOf(entry.get("bdc").asText()))
                        .calendarId(entry.get("calendarId").asText())
                        .yieldCompounding(CompoundingType.valueOf(entry.get("compounding").asText()))
                        .build();

                LocalDate settle = LocalDate.parse(entry.get("settlementDate").asText());
                CompoundingType comp = CompoundingType.valueOf(entry.get("compounding").asText());
                Frequency yieldFreq = Frequency.valueOf(entry.get("yieldFreq").asText());
                BigDecimal yieldRate = new BigDecimal(entry.get("yieldRate").asText());

                PricingResult result = pricingService.price(ts, settle, new Yield(yieldRate, comp, yieldFreq));
                double scaleTo100 = 100.0 / face.doubleValue();

                assertThat(result.cleanPrice().doubleValue() * scaleTo100)
                        .as("%s clean/100", id)
                        .isCloseTo(entry.get("cleanPrice").asDouble() * scaleTo100, within(1e-8));
                assertThat(result.dirtyPrice().doubleValue() * scaleTo100)
                        .as("%s dirty/100", id)
                        .isCloseTo(entry.get("dirtyPrice").asDouble() * scaleTo100, within(1e-8));
                assertThat(result.accruedInterest().doubleValue() * scaleTo100)
                        .as("%s accrued/100", id)
                        .isCloseTo(entry.get("accruedInterest").asDouble() * scaleTo100, within(1e-8));
                assertThat(result.cleanPrice().add(result.accruedInterest()))
                        .isEqualTo(result.dirtyPrice());

                if (!entry.get("macaulayDuration").isNull()) {
                    assertThat(result.macaulayDuration().doubleValue())
                            .as("%s macDur", id)
                            .isCloseTo(entry.get("macaulayDuration").asDouble(), within(1e-8));
                }
                assertThat(result.modifiedDuration().doubleValue())
                        .as("%s modDur", id)
                        .isCloseTo(entry.get("modifiedDuration").asDouble(), within(1e-8));
                assertThat(result.convexity().doubleValue())
                        .as("%s convexity", id)
                        .isCloseTo(entry.get("convexity").asDouble(), within(1e-8));

                // Round-trip yield solve from QuantLib clean price
                Yield solved = pricingService.yield(
                        Bond.of(ts),
                        settle,
                        BigDecimal.valueOf(entry.get("cleanPrice").asDouble()),
                        comp,
                        yieldFreq);
                assertThat(solved.rate().doubleValue())
                        .as("%s yield round-trip", id)
                        .isCloseTo(yieldRate.doubleValue(), within(1e-9));
            }
        }
    }
}
