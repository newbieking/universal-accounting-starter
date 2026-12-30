package io.github.newbieking.accounting.writeoff.internal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProportionalDiscountAllocatorTest {

    private final ProportionalDiscountAllocator allocator = new ProportionalDiscountAllocator();

    @Test
    void allocatesProportionallyWithRemainderOnLastLine() {
        // 120.00 + 80.00 = 200.00, discount 50.00 -> 30.00 + 20.00
        long[] exact = allocator.allocate(new long[]{12000, 8000}, 5000);
        assertArrayEquals(new long[]{3000, 2000}, exact);

        // 100 + 100 + 100 = 300, discount 100 -> 33 + 33 + 34 (remainder on last line)
        long[] rounded = allocator.allocate(new long[]{100, 100, 100}, 100);
        assertArrayEquals(new long[]{33, 33, 34}, rounded);
        assertEquals(100, rounded[0] + rounded[1] + rounded[2]);
    }

    @Test
    void rejectsDiscountExceedingSubtotal() {
        assertThrows(IllegalArgumentException.class, () -> allocator.allocate(new long[]{1000, 2000}, 3001));
    }
}
