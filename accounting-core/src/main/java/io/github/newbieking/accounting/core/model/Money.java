package io.github.newbieking.accounting.core.model;

import java.util.Objects;

/**
 * Immutable money value object in smallest currency unit (minor / cents).
 */
public record Money(long minor, String currency) {

    public static final String CNY = "CNY";

    public Money {
        Objects.requireNonNull(currency, "currency must not be null");
        currency = currency.trim().toUpperCase();
        if (currency.length() != 3) {
            throw new IllegalArgumentException("ISO-4217 3-letter currency code required, got: " + currency);
        }
    }

    public static Money of(long minor, String currency) {
        return new Money(minor, currency);
    }

    public static Money cny(long cents) {
        return new Money(cents, CNY);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.addExact(this.minor, other.minor), this.currency);
    }

    public Money minus(Money other) {
        requireSameCurrency(other);
        return new Money(Math.subtractExact(this.minor, other.minor), this.currency);
    }

    public void requirePositive(String fieldName) {
        if (this.minor <= 0) {
            throw new IllegalArgumentException(fieldName + " must be > 0, got: " + this.minor);
        }
    }

    public void requireNonNegative(String fieldName) {
        if (this.minor < 0) {
            throw new IllegalArgumentException(fieldName + " must be >= 0, got: " + this.minor);
        }
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other money must not be null");
        if (!this.currency.equals(other.currency)) {
            throw new IllegalArgumentException("Currency mismatch: " + this.currency + " vs " + other.currency);
        }
    }
}
