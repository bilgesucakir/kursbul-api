package com.kursbul.api.util;

import java.time.Duration;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/**
 * A global "at most one request every {@code interval}" gate for an outside service (the OpenStreetMap usage policies). Callers
 * get consecutive time slots. A caller whose slot is further away than {@code maxWait} is refused ({@link #acquire()} returns
 * false) instead of waiting; otherwise it sleeps until its slot. An interval of zero switches the throttle off.
 */
public final class RequestThrottle {

    private final long intervalNanos;
    private final long maxWaitNanos;
    private final LongSupplier nanoClock;
    private final LongConsumer sleeper;
    private long nextFreeNanos;
    private boolean used;

    public RequestThrottle(Duration interval, Duration maxWait) {
        this(interval, maxWait, System::nanoTime, nanos -> {
            try {
                Thread.sleep(nanos / 1_000_000L, (int) (nanos % 1_000_000L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** For tests: a fake clock and a sleeper that only moves it. */
    public RequestThrottle(Duration interval, Duration maxWait, LongSupplier nanoClock, LongConsumer sleeper) {
        this.intervalNanos = interval.toNanos();
        this.maxWaitNanos = maxWait.toNanos();
        this.nanoClock = nanoClock;
        this.sleeper = sleeper;
    }

    /** Takes the next slot, sleeping if needed. False when the wait would be longer than the allowed maximum (nothing is taken). */
    public boolean acquire() {
        if (intervalNanos <= 0) {
            return true;
        }
        long wait;
        synchronized (this) {
            long now = nanoClock.getAsLong();
            long slot = used ? Math.max(now, nextFreeNanos) : now;
            wait = slot - now;
            if (wait > maxWaitNanos) {
                return false;
            }
            used = true;
            nextFreeNanos = slot + intervalNanos;
        }
        if (wait > 0) {
            sleeper.accept(wait);
        }
        return true;
    }
}
