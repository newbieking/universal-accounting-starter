package io.github.newbieking.accounting.writeoff.internal;

import io.github.newbieking.accounting.writeoff.spi.DiscountAllocator;

/**
 * Allocates bill-level discount proportionally by line amount, assigning rounding remainder to the last line.
 */
public class ProportionalDiscountAllocator implements DiscountAllocator {

    @Override
    public long[] allocate(long[] lineAmountMinors, long totalDiscountMinor) {
        if (lineAmountMinors == null || lineAmountMinors.length == 0) {
            throw new IllegalArgumentException("lineAmountMinors must not be empty");
        }
        if (totalDiscountMinor < 0) {
            throw new IllegalArgumentException("totalDiscountMinor must be >= 0");
        }

        int n = lineAmountMinors.length;
        long[] result = new long[n];
        if (totalDiscountMinor == 0) {
            return result;
        }

        long subtotal = 0;
        for (long amt : lineAmountMinors) {
            if (amt < 0) {
                throw new IllegalArgumentException("Proportional discount allocation requires non-negative line amounts");
            }
            subtotal = Math.addExact(subtotal, amt);
        }
        if (totalDiscountMinor > subtotal) {
            throw new IllegalArgumentException("totalDiscountMinor exceeds subtotal: " + totalDiscountMinor + " > " + subtotal);
        }

        long allocated = 0;
        for (int i = 0; i < n; i++) {
            if (i == n - 1) {
                result[i] = totalDiscountMinor - allocated;
            } else {
                long share = Math.round((double) totalDiscountMinor * lineAmountMinors[i] / subtotal);
                result[i] = share;
                allocated += share;
            }
        }
        return result;
    }
}
