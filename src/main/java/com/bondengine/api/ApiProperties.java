package com.bondengine.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configurable API resource limits to prevent oversized payloads and batch exhaustion.
 */
@Component
@ConfigurationProperties(prefix = "bondengine.api")
public class ApiProperties {

    private int maxBatchSize = 10_000;
    private long maxRequestBytes = 5L * 1024L * 1024L;

    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    public void setMaxBatchSize(int maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
    }

    public long getMaxRequestBytes() {
        return maxRequestBytes;
    }

    public void setMaxRequestBytes(long maxRequestBytes) {
        this.maxRequestBytes = maxRequestBytes;
    }
}
