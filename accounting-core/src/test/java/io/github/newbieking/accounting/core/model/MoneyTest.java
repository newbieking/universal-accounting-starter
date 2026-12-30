package io.github.newbieking.accounting.core.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {

    @Test
    void addsAndSubtractsSameCurrency() {
        Money a = Money.cny(15000);
        Money b = Money.of(4000, "cny");
        assertEquals(Money.cny(19000), a.plus(b));
        assertEquals(Money.cny(11000), a.minus(b));
    }

    @Test
    void rejectsCrossCurrencyArithmetic() {
        Money cny = Money.cny(1000);
        Money usd = Money.of(1000, "USD");
        assertThrows(IllegalArgumentException.class, () -> cny.plus(usd));
        assertThrows(IllegalArgumentException.class, () -> cny.minus(usd));
    }

    @Test
    void rejectsInvalidCurrencyCode() {
        assertThrows(IllegalArgumentException.class, () -> Money.of(100, "RMB1"));
    }
}
