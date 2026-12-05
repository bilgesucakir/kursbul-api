package com.kursbul.api.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** The throttle on a fake clock: consecutive slots, a refusal beyond the maximum wait, and "off" at zero. */
class RequestThrottleTest {

    private final AtomicLong now = new AtomicLong(1_000_000_000L);
    private final List<Long> slept = new ArrayList<>();

    private RequestThrottle throttle(long intervalMs, long maxWaitMs) {
        return new RequestThrottle(Duration.ofMillis(intervalMs), Duration.ofMillis(maxWaitMs), now::get, nanos -> {
            slept.add(nanos);
            now.addAndGet(nanos);
        });
    }

    @Test
    void theFirstRequestGoesAtOnceAndTheNextOnesWaitForTheirSlot() {
        RequestThrottle t = throttle(1000, 2000);

        assertThat(t.acquire()).isTrue();
        assertThat(slept).isEmpty();
        assertThat(t.acquire()).isTrue();
        assertThat(slept).containsExactly(1_000_000_000L);
        // The clock now stands at the second slot; a third request is one more second away.
        assertThat(t.acquire()).isTrue();
        assertThat(slept).containsExactly(1_000_000_000L, 1_000_000_000L);
    }

    @Test
    void aRequestThatWouldWaitTooLongIsRefusedAndTakesNoSlot() {
        // Three callers arrive at the same instant (the sleeper does not move the clock for them here).
        RequestThrottle same = new RequestThrottle(Duration.ofMillis(1000), Duration.ofMillis(2000), () -> 5L, nanos -> { });

        assertThat(same.acquire()).isTrue();   // wait 0
        assertThat(same.acquire()).isTrue();   // wait 1 s
        assertThat(same.acquire()).isTrue();   // wait 2 s: still allowed (not longer than the maximum)
        assertThat(same.acquire()).isFalse();  // wait 3 s: refused
        assertThat(same.acquire()).isFalse();  // the refusal took no slot
    }

    @Test
    void anIntervalOfZeroSwitchesTheThrottleOff() {
        RequestThrottle t = throttle(0, 0);

        for (int i = 0; i < 100; i++) {
            assertThat(t.acquire()).isTrue();
        }
        assertThat(slept).isEmpty();
    }

    @Test
    void aGapLongerThanTheIntervalNeedsNoWait() {
        RequestThrottle t = throttle(1000, 2000);
        assertThat(t.acquire()).isTrue();
        now.addAndGet(5_000_000_000L);

        assertThat(t.acquire()).isTrue();
        assertThat(slept).isEmpty();
    }
}
