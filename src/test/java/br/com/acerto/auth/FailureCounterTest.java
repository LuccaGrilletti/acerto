package br.com.acerto.auth;

import br.com.acerto.MutableClock;
import br.com.acerto.auth.FailureCounter.Limit;
import br.com.acerto.auth.FailureCounter.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FailureCounterTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 22, 12, 0);
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final MutableClock clock = new MutableClock(START, ZoneOffset.UTC);
    private final FailureCounter<String> counter = new FailureCounter<>(new Limit(3, WINDOW), clock);

    private void reserve(int times) {
        for (int i = 0; i < times; i++) {
            assertEquals(Outcome.ALLOWED, counter.reserve("key"));
        }
    }

    @Test
    @DisplayName("Allows up to the limit, then refuses, telling the first refusal apart")
    void refusesPastTheLimit() {
        reserve(3);

        assertEquals(Outcome.FIRST_REFUSAL, counter.reserve("key"));
        assertEquals(Outcome.REFUSED, counter.reserve("key"));
        assertEquals(Outcome.ALLOWED, counter.reserve("other"));
    }

    @Test
    @DisplayName("The window ends on time even if attempts go on while refused")
    void windowIsNotExtended() {
        reserve(3);
        clock.set(START.plus(WINDOW).minusSeconds(1));
        assertEquals(Outcome.FIRST_REFUSAL, counter.reserve("key"));

        clock.set(START.plus(WINDOW));
        reserve(3);
        assertEquals(Outcome.FIRST_REFUSAL, counter.reserve("key"));
    }

    @Test
    @DisplayName("A released place can be used again, and releasing never goes below zero")
    void releases() {
        counter.release("key");
        reserve(3);
        counter.release("key");

        reserve(1);
        assertEquals(Outcome.FIRST_REFUSAL, counter.reserve("key"));
    }

    @Test
    @DisplayName("Forgetting starts over, for one key or for those that match")
    void forgets() {
        reserve(3);
        counter.forget("key");
        reserve(3);
        counter.forgetIf("key"::equals);
        reserve(3);
    }

    @Test
    @DisplayName("Parallel attempts cannot pass the limit together")
    void isAtomic() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Outcome> attempt = () -> counter.reserve("key");
            long allowed = executor.invokeAll(IntStream.range(0, 200).mapToObj(i -> attempt).toList()).stream()
                    .filter(result -> result.resultNow() == Outcome.ALLOWED)
                    .count();

            assertEquals(3, allowed);
        }
    }

    @Test
    @DisplayName("Rejects a limit that would block everyone or never end")
    void rejectsInvalidLimit() {
        assertThrows(IllegalArgumentException.class, () -> new Limit(0, WINDOW));
        assertThrows(IllegalArgumentException.class, () -> new Limit(3, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new Limit(3, null));
    }
}
