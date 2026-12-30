package io.github.newbieking.accounting.writeoff.spi;

/**
 * Determines the reverse-refund priority when dismantling writeoff allocations during a red refund.
 * Lower values are refunded first.
 */
public interface RefundPriorityStrategy {

    int priorityOf(String sourceType, String sourceLabel);
}
