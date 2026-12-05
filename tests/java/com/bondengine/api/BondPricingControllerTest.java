package com.bondengine.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BondPricingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static String sampleTermSheetJson(String id) {
        return """
                {
                  "instrumentId": "%s",
                  "faceValue": "1000.00",
                  "currency": "INR",
                  "couponRate": "0.0725",
                  "issueDate": "2025-01-15",
                  "maturityDate": "2030-01-15",
                  "frequency": "SEMI_ANNUAL",
                  "dayCount": "ACT_ACT_ICMA",
                  "businessDayConvention": "MODIFIED_FOLLOWING",
                  "calendarId": "IN_SAMPLE"
                }
                """.formatted(id);
    }

    private static String sampleCurveJson() {
        return """
                {
                  "valuationDate": "2025-04-10",
                  "dayCount": "ACT_365_FIXED",
                  "quoteType": "ZERO_RATE",
                  "compounding": "CONTINUOUS",
                  "interpolation": "LINEAR_ZERO_RATE",
                  "extrapolation": "FLAT",
                  "pillars": [
                    { "tenorYears": "0.5", "value": "0.064" },
                    { "tenorYears": "2.0", "value": "0.068" },
                    { "tenorYears": "5.0", "value": "0.071" }
                  ]
                }
                """;
    }

    @Test
    void priceEndpointHandlesFlatYieldAndCurveAndRejectsAmbiguousInput() throws Exception {
        String yieldReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": "0.0725" },
                  "includeSchedule": true
                }
                """.formatted(sampleTermSheetJson("API-PRICE-01"));

        MvcResult pricedResult = mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(yieldReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.instrumentId", is("API-PRICE-01")))
                .andExpect(jsonPath("$.pricingMode", is("FLAT_YIELD")))
                .andExpect(jsonPath("$.cleanPrice").isString())
                .andExpect(jsonPath("$.dirtyPrice").isString())
                .andExpect(jsonPath("$.priceYieldElasticity", notNullValue()))
                .andExpect(jsonPath("$.schedule", hasSize(10)))
                .andReturn();

        JsonNode pricedJson = objectMapper.readTree(pricedResult.getResponse().getContentAsString());
        String cleanPrice = pricedJson.get("cleanPrice").asText();

        // Round-trip /yield using cleanPrice from /price
        String solveYieldReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "cleanPrice": "%s"
                }
                """.formatted(sampleTermSheetJson("API-PRICE-01"), cleanPrice);

        MvcResult yieldResult = mockMvc.perform(post("/api/v1/yield")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(solveYieldReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.yield").isString())
                .andReturn();
        JsonNode yieldJson = objectMapper.readTree(yieldResult.getResponse().getContentAsString());
        org.assertj.core.api.Assertions.assertThat(Double.parseDouble(yieldJson.get("yield").asText()))
                .isCloseTo(0.0725, org.assertj.core.api.Assertions.within(1e-9));

        // Curve-based pricing
        String curvePriceReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "curve": %s
                }
                """.formatted(sampleTermSheetJson("API-CURVE-01"), sampleCurveJson());

        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(curvePriceReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pricingMode", is("ZERO_CURVE")))
                .andExpect(jsonPath("$.cleanPrice").isString());

        // Ambiguous request with both yield and curve -> RFC 7807 400
        String ambiguousReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": "0.07" },
                  "curve": %s
                }
                """.formatted(sampleTermSheetJson("AMBIG"), sampleCurveJson());

        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ambiguousReq))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("MISSING_REQUIRED_FIELD")));
    }

    @Test
    void scheduleRiskZSpreadAndDemandElasticityEndpointsWork() throws Exception {
        mockMvc.perform(post("/api/v1/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"termSheet\": " + sampleTermSheetJson("SCHED-01") + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashFlowCount", is(10)))
                .andExpect(jsonPath("$.cashFlows", hasSize(10)));

        String riskReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": "0.068" }
                }
                """.formatted(sampleTermSheetJson("RISK-01"));

        mockMvc.perform(post("/api/v1/risk")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(riskReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.macaulayDuration").isString())
                .andExpect(jsonPath("$.modifiedDuration").isString())
                .andExpect(jsonPath("$.convexity").isString())
                .andExpect(jsonPath("$.dv01").isString())
                .andExpect(jsonPath("$.priceYieldElasticity").isString());

        String zSpreadReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "curve": %s,
                  "cleanPrice": "995.00"
                }
                """.formatted(sampleTermSheetJson("ZSPREAD-01"), sampleCurveJson());

        mockMvc.perform(post("/api/v1/curve/zspread")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(zSpreadReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zSpread").isString());

        String demandReq = """
                {
                  "bids": [
                    { "price": "98.50", "quantity": "6800.00" },
                    { "price": "99.50", "quantity": "5580.00" },
                    { "price": "100.50", "quantity": "4580.00" },
                    { "price": "101.50", "quantity": "3760.00" }
                  ],
                  "targetQuantity": "4500.00"
                }
                """;

        mockMvc.perform(post("/api/v1/elasticity/demand")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(demandReq))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysis.reliable", is(true)))
                .andExpect(jsonPath("$.suggestedClearingPrice").isString());
    }

    @Test
    void batchEndpointPreservesOrderAndIsolatesFailures() throws Exception {
        String batchJson = """
                {
                  "items": [
                    {
                      "termSheet": %s,
                      "settlementDate": "2025-04-10",
                      "yield": { "rate": "0.070" }
                    },
                    {
                      "termSheet": {
                        "instrumentId": "BAD-MISSING-FACE",
                        "currency": "USD",
                        "couponRate": "0.05",
                        "issueDate": "2025-01-15",
                        "maturityDate": "2030-01-15",
                        "frequency": "ANNUAL",
                        "dayCount": "ACT_365_FIXED",
                        "businessDayConvention": "FOLLOWING",
                        "calendarId": "WEEKEND_ONLY"
                      },
                      "settlementDate": "2025-04-10",
                      "yield": { "rate": "0.05" }
                    },
                    {
                      "termSheet": %s,
                      "settlementDate": "2035-01-15",
                      "yield": { "rate": "0.070" }
                    },
                    {
                      "termSheet": %s,
                      "settlementDate": "2025-04-10",
                      "curve": %s
                    }
                  ]
                }
                """.formatted(
                sampleTermSheetJson("BATCH-OK-1"),
                sampleTermSheetJson("BATCH-BAD-SETTLE"),
                sampleTermSheetJson("BATCH-OK-CURVE"),
                sampleCurveJson());

        mockMvc.perform(post("/api/v1/price/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount", is(4)))
                .andExpect(jsonPath("$.successCount", is(2)))
                .andExpect(jsonPath("$.failureCount", is(2)))
                .andExpect(jsonPath("$.items[0].index", is(0)))
                .andExpect(jsonPath("$.items[0].success", is(true)))
                .andExpect(jsonPath("$.items[1].index", is(1)))
                .andExpect(jsonPath("$.items[1].success", is(false)))
                .andExpect(jsonPath("$.items[1].errorCode", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.items[2].index", is(2)))
                .andExpect(jsonPath("$.items[2].success", is(false)))
                .andExpect(jsonPath("$.items[2].errorCode", is("INVALID_DATE_RANGE")))
                .andExpect(jsonPath("$.items[3].index", is(3)))
                .andExpect(jsonPath("$.items[3].success", is(true)));
    }

    @Test
    void rejectsMalformedJsonMissingFieldsNanInfinityAndUnbracketedYieldWithRfc7807() throws Exception {
        // Malformed JSON
        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ malformed json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("MALFORMED_REQUEST")));

        // NaN / Infinity in JSON
        String nanPayload = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": NaN }
                }
                """.formatted(sampleTermSheetJson("NAN-TEST"));

        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(nanPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("MALFORMED_REQUEST")));

        String quotedInfinityPayload = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": "Infinity" }
                }
                """.formatted(sampleTermSheetJson("INF-TEST"));

        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(quotedInfinityPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("MALFORMED_REQUEST")));

        // Missing required fields -> Bean Validation 400
        mockMvc.perform(post("/api/v1/schedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"termSheet\": {\"currency\": \"USD\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("VALIDATION_ERROR")))
                .andExpect(jsonPath("$.violations", notNullValue()));

        // Negative cleanPrice -> 422 YIELD_NOT_FOUND
        String badYieldReq = """
                {
                  "termSheet": %s,
                  "settlementDate": "2025-04-10",
                  "cleanPrice": "-50.00"
                }
                """.formatted(sampleTermSheetJson("BAD-YIELD"));

        mockMvc.perform(post("/api/v1/yield")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badYieldReq))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode", is("YIELD_NOT_FOUND")));
    }

    @Test
    void healthOpenApiAndStaticUiAreAccessible() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/api/v1/price")));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("High-Precision Bond Pricing Engine")));
    }
}
