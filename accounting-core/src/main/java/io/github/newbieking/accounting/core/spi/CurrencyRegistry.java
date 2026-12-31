package io.github.newbieking.accounting.core.spi;

import io.github.newbieking.accounting.core.model.CurrencyDef;

import java.math.BigDecimal;

/**
 * SPI for ISO 4217 currency validation, major/minor conversion, and line-level rounding.
 */
public interface CurrencyRegistry {

    CurrencyDef require(String currencyCode);

    /**
     * Converts a major-unit decimal amount into minor-unit integer, rejecting excess decimal precision.
     */
    long toMinorExact(BigDecimal majorAmount, String currencyCode);

    /**
     * Converts minor-unit integer back to major-unit BigDecimal with the currency's exact scale.
     */
    BigDecimal fromMinor(long minorAmount, String currencyCode);

    /**
     * Rounds each line to minor units and assigns any rounding residual to the last line
     * so that sum(result) equals the rounded total.
     */
    long[] roundLinesToMinor(BigDecimal[] majorLines, String currencyCode);
}
