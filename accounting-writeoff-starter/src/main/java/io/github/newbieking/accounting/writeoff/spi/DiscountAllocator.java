package io.github.newbieking.accounting.writeoff.spi;

/**
 * Allocates a bill-level discount across bill lines so line net amounts sum exactly to bill total.
 */
public interface DiscountAllocator {

    long[] allocate(long[] lineAmountMinors, long totalDiscountMinor);
}
