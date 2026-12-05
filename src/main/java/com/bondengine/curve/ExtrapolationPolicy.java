package com.bondengine.curve;

/**
 * Behavior when querying a curve outside its {@code [minTenor, maxTenor]} pillar range.
 */
public enum ExtrapolationPolicy {
    FLAT,
    ERROR
}
