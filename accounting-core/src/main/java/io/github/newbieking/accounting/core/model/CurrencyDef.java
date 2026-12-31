package io.github.newbieking.accounting.core.model;

import java.math.RoundingMode;
import java.util.Objects;

/**
 * ISO 4217 currency precision metadata.
 */
public record CurrencyDef(
        String code,
        int minorUnits,
        RoundingMode roundingMode,
        String name
) {
    public CurrencyDef {
        Objects.requireNonNull(code, "code must not be null");
        code = code.trim().toUpperCase();
        if (code.length() != 3) {
            throw new IllegalArgumentException("ISO-4217 3-letter currency code required, got: " + code);
        }
        if (minorUnits < 0 || minorUnits > 4) {
            throw new IllegalArgumentException("minorUnits must be between 0 and 4, got: " + minorUnits);
        }
        Objects.requireNonNull(roundingMode, "roundingMode must not be null");
        Objects.requireNonNull(name, "name must not be null");
    }
}
