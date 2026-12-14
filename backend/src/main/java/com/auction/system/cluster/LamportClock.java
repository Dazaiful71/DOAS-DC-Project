package com.auction.system.cluster;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lamport logical clock. tick() for local/send events, onReceive() when a message carrying a
 * timestamp arrives: clock = max(local, received) + 1. It only ever moves forward.
 */
@Component
public class LamportClock {
    private final AtomicLong clock = new AtomicLong();

    public long tick() { return clock.incrementAndGet(); }

    public long onReceive(long received) { return clock.updateAndGet(c -> Math.max(c, received) + 1); }

    public long get() { return clock.get(); }
}
