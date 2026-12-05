package com.bondengine.common;

/**
 * Thrown when a holiday calendar resource or external file cannot be loaded or parsed.
 */
public final class CalendarLoadException extends BondEngineException {

    /**
     * Creates a {@code CalendarLoadException}.
     *
     * @param message diagnostic description
     */
    public CalendarLoadException(String message) {
        super(ErrorCode.INVALID_CALENDAR, message);
    }

    /**
     * Creates a {@code CalendarLoadException} wrapping an I/O or parse failure.
     *
     * @param message diagnostic description
     * @param cause   underlying exception
     */
    public CalendarLoadException(String message, Throwable cause) {
        super(ErrorCode.INVALID_CALENDAR, message, cause);
    }
}
