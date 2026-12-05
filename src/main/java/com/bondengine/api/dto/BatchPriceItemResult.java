package com.bondengine.api.dto;

/**
 * Per-item outcome inside a {@link BatchPriceResponse}, preserving input index order.
 */
public record BatchPriceItemResult(
        int index,
        String instrumentId,
        boolean success,
        PriceResponse result,
        String errorCode,
        String errorMessage) {
}
