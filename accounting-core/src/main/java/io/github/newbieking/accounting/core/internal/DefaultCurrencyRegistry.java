package io.github.newbieking.accounting.core.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import io.github.newbieking.accounting.core.model.CurrencyDef;
import io.github.newbieking.accounting.core.spi.CurrencyRegistry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Default in-memory ISO 4217 currency registry.
 */
public class DefaultCurrencyRegistry implements CurrencyRegistry {

    private static final List<CurrencyDef> DEFAULTS = List.of(
            new CurrencyDef("CNY", 2, RoundingMode.HALF_UP, "Chinese Yuan"),
            new CurrencyDef("USD", 2, RoundingMode.HALF_UP, "US Dollar"),
            new CurrencyDef("EUR", 2, RoundingMode.HALF_UP, "Euro"),
            new CurrencyDef("GBP", 2, RoundingMode.HALF_UP, "British Pound"),
            new CurrencyDef("HKD", 2, RoundingMode.HALF_UP, "Hong Kong Dollar"),
            new CurrencyDef("JPY", 0, RoundingMode.HALF_UP, "Japanese Yen"),
            new CurrencyDef("KRW", 0, RoundingMode.HALF_UP, "South Korean Won"),
            new CurrencyDef("VND", 0, RoundingMode.HALF_UP, "Vietnamese Dong"),
            new CurrencyDef("KWD", 3, RoundingMode.HALF_UP, "Kuwaiti Dinar"),
            new CurrencyDef("BHD", 3, RoundingMode.HALF_UP, "Bahraini Dinar")
    );

    private final Map<String, CurrencyDef> registry;

    public DefaultCurrencyRegistry() {
        this(DEFAULTS);
    }

    public DefaultCurrencyRegistry(List<CurrencyDef> definitions) {
        this.registry = definitions.stream()
                .collect(Collectors.toUnmodifiableMap(CurrencyDef::code, d -> d));
    }

    @Override
    public CurrencyDef require(String currencyCode) {
        if (currencyCode == null || currencyCode.isBlank()) {
            throw new AccountingException(AccountingErrorCode.CURRENCY_NOT_DEFINED, "Currency code must not be blank");
        }
        String normalized = currencyCode.trim().toUpperCase();
        CurrencyDef def = registry.get(normalized);
        if (def == null) {
            throw new AccountingException(AccountingErrorCode.CURRENCY_NOT_DEFINED, "Currency not defined: " + normalized);
        }
        return def;
    }

    @Override
    public long toMinorExact(BigDecimal majorAmount, String currencyCode) {
        Objects.requireNonNull(majorAmount, "majorAmount must not be null");
        CurrencyDef def = require(currencyCode);
        BigDecimal scaled = majorAmount.movePointRight(def.minorUnits());
        BigDecimal stripped = scaled.stripTrailingZeros();
        if (stripped.scale() > 0) {
            throw new AccountingException(
                    AccountingErrorCode.INVALID_ARGUMENT,
                    "Amount " + majorAmount + " exceeds " + def.minorUnits() + " decimal places for " + def.code()
            );
        }
        return scaled.longValueExact();
    }

    @Override
    public BigDecimal fromMinor(long minorAmount, String currencyCode) {
        CurrencyDef def = require(currencyCode);
        return BigDecimal.valueOf(minorAmount, def.minorUnits());
    }

    @Override
    public long[] roundLinesToMinor(BigDecimal[] majorLines, String currencyCode) {
        CurrencyDef def = require(currencyCode);
        if (majorLines == null || majorLines.length == 0) {
            return new long[0];
        }
        BigDecimal totalMajor = BigDecimal.ZERO;
        for (BigDecimal line : majorLines) {
            Objects.requireNonNull(line, "majorLines element must not be null");
            totalMajor = totalMajor.add(line);
        }
        long expectedTotalMinor = totalMajor.movePointRight(def.minorUnits())
                .setScale(0, def.roundingMode())
                .longValueExact();

        long[] result = new long[majorLines.length];
        long sum = 0L;
        for (int i = 0; i < majorLines.length; i++) {
            long minor = majorLines[i].movePointRight(def.minorUnits())
                    .setScale(0, def.roundingMode())
                    .longValueExact();
            result[i] = minor;
            sum = Math.addExact(sum, minor);
        }
        result[result.length - 1] = Math.addExact(result[result.length - 1], expectedTotalMinor - sum);
        return result;
    }
}
