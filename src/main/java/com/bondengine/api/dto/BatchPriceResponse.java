package com.bondengine.api.dto;

import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/price/batch}.
 */
public record BatchPriceResponse(
        int totalCount,
        int successCount,
        int failureCount,
        List<BatchPriceItemResult> items) {
}
