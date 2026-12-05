package com.bondengine.schedule;

import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Thread-safe, bounded Caffeine-cached service for generating deterministic bond cash-flow schedules.
 */
@Service
public class ScheduleService {

    /**
     * Default maximum number of cached schedules.
     */
    public static final long DEFAULT_MAX_CACHE_SIZE = 10_000L;

    private final Cache<ScheduleCacheKey, List<CashFlow>> cache;
    private final boolean cacheEnabled;

    /**
     * Creates a {@link ScheduleService} with default cache configuration.
     */
    public ScheduleService() {
        this(DEFAULT_MAX_CACHE_SIZE, true);
    }

    /**
     * Creates a {@link ScheduleService} with explicit cache size and enablement flag.
     *
     * @param maxCacheSize maximum number of distinct term-sheet schedules retained in memory
     * @param cacheEnabled whether Caffeine caching is enabled
     */
    @Autowired
    public ScheduleService(
            @Value("${bondengine.schedule.cache-max-size:10000}") long maxCacheSize,
            @Value("${bondengine.schedule.cache-enabled:true}") boolean cacheEnabled) {
        if (maxCacheSize < 0) {
            throw new IllegalArgumentException("maxCacheSize must be >= 0: " + maxCacheSize);
        }
        this.cacheEnabled = cacheEnabled;
        this.cache = Caffeine.newBuilder()
                .maximumSize(maxCacheSize)
                .recordStats()
                .build();
    }

    /**
     * Returns the immutable cash-flow schedule for {@code termSheet}, resolving its calendar
     * and hitting the bounded cache when enabled.
     *
     * @param termSheet validated bond term sheet
     * @return immutable cash-flow schedule
     */
    public List<CashFlow> generate(TermSheet termSheet) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        return generate(Bond.of(termSheet));
    }

    /**
     * Returns the immutable cash-flow schedule for {@code bond}, hitting the bounded cache when enabled.
     *
     * @param bond validated bond with resolved calendar
     * @return immutable cash-flow schedule
     */
    public List<CashFlow> generate(Bond bond) {
        Objects.requireNonNull(bond, "bond must not be null");
        if (!cacheEnabled) {
            return generateUncached(bond);
        }
        ScheduleCacheKey key = ScheduleCacheKey.of(bond);
        return cache.get(key, ignored -> ScheduleGenerator.generate(bond));
    }

    /**
     * Generates the cash-flow schedule directly without reading or populating the cache.
     *
     * @param bond validated bond
     * @return immutable cash-flow schedule
     */
    public List<CashFlow> generateUncached(Bond bond) {
        Objects.requireNonNull(bond, "bond must not be null");
        return ScheduleGenerator.generate(bond);
    }

    /**
     * Returns Caffeine cache statistics for observability and benchmarks.
     *
     * @return cache statistics
     */
    public CacheStats cacheStats() {
        return cache.stats();
    }

    /**
     * Returns the current approximate number of entries in the schedule cache.
     *
     * @return estimated entry count
     */
    public long estimatedCacheSize() {
        return cache.estimatedSize();
    }

    /**
     * Clears all cached schedules.
     */
    public void invalidateAll() {
        cache.invalidateAll();
    }
}
