package com.bondengine.api;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "bondengine.api.max-batch-size=3",
    "bondengine.api.max-request-bytes=2048"
})
class ApiLimitsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rejectsHugeBatchExceedingConfiguredLimit() throws Exception {
        String item = """
                {
                  "termSheet": {
                    "instrumentId": "B1",
                    "faceValue": "100",
                    "currency": "USD",
                    "couponRate": "0.05",
                    "issueDate": "2025-01-15",
                    "maturityDate": "2027-01-15",
                    "frequency": "ANNUAL",
                    "dayCount": "ACT_365_FIXED",
                    "businessDayConvention": "UNADJUSTED",
                    "calendarId": "WEEKEND_ONLY"
                  },
                  "settlementDate": "2025-04-10",
                  "yield": { "rate": "0.05" }
                }
                """;
        String batchOfFour = "{\"items\": [" + item + "," + item + "," + item + "," + item + "]}";

        mockMvc.perform(post("/api/v1/price/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchOfFour))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("BATCH_LIMIT_EXCEEDED")));
    }

    @Test
    void rejectsOversizedPayloadExceedingRequestByteLimit() throws Exception {
        String hugeBody = "{\"padding\":\"" + "x".repeat(3000) + "\"}";

        mockMvc.perform(post("/api/v1/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(hugeBody))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("REQUEST_TOO_LARGE")));
    }
}
