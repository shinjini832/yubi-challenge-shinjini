package com.bondengine.convention;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Enum-keyed registry of {@link BusinessDayConvention} strategies.
 */
public final class BusinessDayRegistry {

    private static final Map<BusinessDayConventionType, BusinessDayConvention> CONVENTIONS;

    static {
        EnumMap<BusinessDayConventionType, BusinessDayConvention> map =
                new EnumMap<>(BusinessDayConventionType.class);
        register(map, new FollowingBusinessDayConvention());
        register(map, new ModifiedFollowingBusinessDayConvention());
        register(map, new PrecedingBusinessDayConvention());
        register(map, new UnadjustedBusinessDayConvention());
        CONVENTIONS = Collections.unmodifiableMap(map);
    }

    private BusinessDayRegistry() {
    }

    private static void register(Map<BusinessDayConventionType, BusinessDayConvention> map,
                                 BusinessDayConvention convention) {
        map.put(convention.type(), convention);
    }

    /**
     * Returns the {@link BusinessDayConvention} registered for {@code type}.
     *
     * @param type business-day convention type
     * @return strategy instance
     */
    public static BusinessDayConvention get(BusinessDayConventionType type) {
        if (type == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "BusinessDayConventionType must not be null");
        }
        BusinessDayConvention convention = CONVENTIONS.get(type);
        if (convention == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.UNSUPPORTED_CONVENTION, "Unsupported business day convention: " + type);
        }
        return convention;
    }
}
