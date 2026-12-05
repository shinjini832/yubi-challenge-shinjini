package com.bondengine.convention;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Enum-keyed registry of {@link DayCountConvention} strategies.
 */
public final class DayCountRegistry {

    private static final Map<DayCountType, DayCountConvention> CONVENTIONS;

    static {
        EnumMap<DayCountType, DayCountConvention> map = new EnumMap<>(DayCountType.class);
        register(map, new Thirty360UsDayCount());
        register(map, new ThirtyE360DayCount());
        register(map, new Actual360DayCount());
        register(map, new Actual365FixedDayCount());
        register(map, new ActualActualIsdaDayCount());
        register(map, new ActualActualIcmaDayCount());
        CONVENTIONS = Collections.unmodifiableMap(map);
    }

    private DayCountRegistry() {
    }

    private static void register(Map<DayCountType, DayCountConvention> map, DayCountConvention convention) {
        map.put(convention.type(), convention);
    }

    /**
     * Returns the {@link DayCountConvention} registered for {@code type}.
     *
     * @param type day-count type
     * @return strategy instance
     */
    public static DayCountConvention get(DayCountType type) {
        if (type == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "DayCountType must not be null");
        }
        DayCountConvention convention = CONVENTIONS.get(type);
        if (convention == null) {
            throw new InvalidTermSheetException(ErrorCode.UNSUPPORTED_CONVENTION, "Unsupported day count: " + type);
        }
        return convention;
    }
}
