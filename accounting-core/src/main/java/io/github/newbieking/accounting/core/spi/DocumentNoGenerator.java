package io.github.newbieking.accounting.core.spi;

/**
 * Document number generator SPI (replaceable by Snowflake or dedicated sequence service).
 */
public interface DocumentNoGenerator {

    String nextNo(String tenantId, String prefix);
}
