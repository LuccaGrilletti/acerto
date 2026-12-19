package br.com.acerto;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** A clock tests move by hand, to check rules that depend on the time of day. */
public class MutableClock extends Clock {

    private final ZoneId zone;
    private Instant instant;

    public MutableClock(LocalDateTime start, ZoneId zone) {
        this.zone = zone;
        set(start);
    }

    /** Moves the clock to {@code time}, read in the clock's zone. */
    public void set(LocalDateTime time) {
        this.instant = time.atZone(zone).toInstant();
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException("Fixed zone");
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
