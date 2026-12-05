package com.bondengine.api;

/**
 * Thrown when a batch pricing request exceeds the configured {@code bondengine.api.max-batch-size}.
 */
public final class BatchSizeExceededException extends RuntimeException {

    private final int actualSize;
    private final int maxAllowed;

    /**
     * Creates a {@code BatchSizeExceededException}.
     *
     * @param actualSize number of items in the batch request
     * @param maxAllowed configured batch size limit
     */
    public BatchSizeExceededException(int actualSize, int maxAllowed) {
        super("Batch size " + actualSize + " exceeds maximum allowed limit of " + maxAllowed);
        this.actualSize = actualSize;
        this.maxAllowed = maxAllowed;
    }

    public int getActualSize() {
        return actualSize;
    }

    public int getMaxAllowed() {
        return maxAllowed;
    }
}
