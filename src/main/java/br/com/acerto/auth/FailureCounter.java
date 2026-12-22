package br.com.acerto.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Predicate;

/**
 * Counts failures per key in fixed windows, in memory (ADR-0015). The window starts at the first
 * failure and is not extended by later ones, so a refusal always ends. An attempt takes its place
 * in the count before its outcome is known and gives it back if it did not fail; counting only
 * afterwards would let parallel requests pass the limit together.
 */
final class FailureCounter<K> {

    /** Bounds the memory an attacker can fill with made-up keys. */
    private static final int MAX_KEYS = 100_000;

    enum Outcome {
        ALLOWED,
        /** The first refusal of the window, worth logging; the next ones are {@link #REFUSED}. */
        FIRST_REFUSAL,
        REFUSED
    }

    /** How many failures a key may have within the window before attempts are refused. */
    record Limit(int maxFailures, Duration window) {

        Limit {
            if (maxFailures < 1) {
                throw new IllegalArgumentException("Max failures must be at least 1");
            }
            if (window == null || window.isNegative() || window.isZero()) {
                throw new IllegalArgumentException("Window must be positive");
            }
        }
    }

    private record Window(int failures, Instant end, Outcome lastOutcome) {
    }

    private final Limit limit;
    private final Clock clock;
    private final Cache<K, Window> windows;

    FailureCounter(Limit limit, Clock clock) {
        this.limit = limit;
        this.clock = clock;
        // Only cleans up: whether a window is over is decided by its end, never by the eviction.
        this.windows = Caffeine.newBuilder().maximumSize(MAX_KEYS).expireAfterWrite(limit.window()).build();
    }

    /** Takes one place in the key's count, unless the count is already at the limit. */
    Outcome reserve(K key) {
        Instant now = clock.instant();
        return windows.asMap().compute(key, (k, current) -> {
            if (current == null || !now.isBefore(current.end())) {
                return new Window(1, now.plus(limit.window()), Outcome.ALLOWED);
            }
            if (current.failures() < limit.maxFailures()) {
                return new Window(current.failures() + 1, current.end(), Outcome.ALLOWED);
            }
            Outcome refusal = current.lastOutcome() == Outcome.ALLOWED ? Outcome.FIRST_REFUSAL : Outcome.REFUSED;
            return new Window(current.failures(), current.end(), refusal);
        }).lastOutcome();
    }

    /** Gives back one reserved place. */
    void release(K key) {
        windows.asMap().computeIfPresent(key, (k, current) -> current.failures() <= 1
                ? null
                : new Window(current.failures() - 1, current.end(), current.lastOutcome()));
    }

    void forget(K key) {
        windows.invalidate(key);
    }

    void forgetIf(Predicate<K> condition) {
        windows.asMap().keySet().removeIf(condition);
    }
}
