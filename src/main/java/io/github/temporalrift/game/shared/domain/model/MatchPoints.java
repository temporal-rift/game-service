package io.github.temporalrift.game.shared.domain.model;

import java.util.Collection;
import java.util.Objects;

/**
 * An exact, non-negative number of match points, always held in lowest terms. Tied places share the mean of their
 * awards, so match points are fractions; keeping them exact means ties between seats are decided without rounding.
 */
public record MatchPoints(int numerator, int denominator) implements Comparable<MatchPoints> {

    public static final MatchPoints ZERO = new MatchPoints(0, 1);

    public MatchPoints {
        if (numerator < 0) {
            throw new IllegalArgumentException("match points must not be negative: " + numerator);
        }
        if (denominator < 1) {
            throw new IllegalArgumentException("match points denominator must be at least 1: " + denominator);
        }
        int divisor = gcd(numerator, denominator);
        numerator /= divisor;
        denominator /= divisor;
    }

    public static MatchPoints of(int whole) {
        return new MatchPoints(whole, 1);
    }

    /** The mean of {@code values}; zero for an empty collection. */
    public static MatchPoints mean(Collection<Integer> values) {
        Objects.requireNonNull(values, "values must not be null");
        if (values.isEmpty()) {
            return ZERO;
        }
        int sum = values.stream().mapToInt(Integer::intValue).sum();
        return new MatchPoints(sum, values.size());
    }

    public MatchPoints plus(MatchPoints other) {
        Objects.requireNonNull(other, "other must not be null");
        return new MatchPoints(
                Math.addExact(
                        Math.multiplyExact(numerator, other.denominator),
                        Math.multiplyExact(other.numerator, denominator)),
                Math.multiplyExact(denominator, other.denominator));
    }

    @Override
    public int compareTo(MatchPoints other) {
        return Long.compare((long) numerator * other.denominator, (long) other.numerator * denominator);
    }

    /** The greatest common divisor, iterative; 1 for 0 and 0 so a zero numerator keeps denominator 1. */
    private static int gcd(int a, int b) {
        int larger = a;
        int smaller = b;
        while (smaller != 0) {
            int remainder = larger % smaller;
            larger = smaller;
            smaller = remainder;
        }
        return larger == 0 ? 1 : larger;
    }
}
