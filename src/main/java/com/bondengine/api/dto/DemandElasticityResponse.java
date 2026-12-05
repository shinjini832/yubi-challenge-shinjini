package com.bondengine.api.dto;

import com.bondengine.elasticity.DemandElasticityResult;
import java.math.BigDecimal;

/**
 * Response DTO for {@code POST /api/v1/elasticity/demand}.
 */
public record DemandElasticityResponse(
        DemandElasticityResult analysis,
        BigDecimal targetQuantity,
        BigDecimal suggestedClearingPrice) {
}
