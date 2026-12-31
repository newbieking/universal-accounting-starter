package io.github.newbieking.accounting.core.internal;

import io.github.newbieking.accounting.core.exception.AccountingErrorCode;
import io.github.newbieking.accounting.core.exception.AccountingException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultCurrencyRegistryTest {

    private final DefaultCurrencyRegistry registry = new DefaultCurrencyRegistry();

    @Test
    void convertsMajorAndMinorAcrossPrecisions() {
        assertEquals(1234L, registry.toMinorExact(new BigDecimal("12.34"), "CNY"));
        assertEquals(new BigDecimal("12.34"), registry.fromMinor(1234L, "CNY"));

        assertEquals(500L, registry.toMinorExact(new BigDecimal("500"), "JPY"));
        assertEquals(new BigDecimal("500"), registry.fromMinor(500L, "JPY"));

        assertEquals(1250L, registry.toMinorExact(new BigDecimal("1.250"), "KWD"));
        assertEquals(new BigDecimal("1.250"), registry.fromMinor(1250L, "KWD"));
    }

    @Test
    void rejectsExcessScaleAndUnknownCurrency() {
        AccountingException scaleEx = assertThrows(
                AccountingException.class,
                () -> registry.toMinorExact(new BigDecimal("100.50"), "JPY")
        );
        assertEquals(AccountingErrorCode.INVALID_ARGUMENT, scaleEx.getErrorCode());

        AccountingException unknownEx = assertThrows(
                AccountingException.class,
                () -> registry.require("XXX")
        );
        assertEquals(AccountingErrorCode.CURRENCY_NOT_DEFINED, unknownEx.getErrorCode());
    }

    @Test
    void roundsLinesWithResidualOnLastLine() {
        // 10.00 split into 3 equal parts: 3.333... -> [333, 333, 334] cents
        BigDecimal third = new BigDecimal("3.333333");
        long[] rounded = registry.roundLinesToMinor(new BigDecimal[]{third, third, third}, "CNY");
        assertArrayEquals(new long[]{333L, 333L, 334L}, rounded);
    }
}
