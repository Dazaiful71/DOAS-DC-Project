package com.auction.system.cluster;

import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Physical cluster time = this machine's wall clock + an offset agreed by Berkeley synchronization.
 * Auction deadlines are compared against this, so every node agrees on when an auction ends even if
 * the host clocks drift. (Logical ordering is the LamportClock's job, not this one's.)
 */
@Component
public class ClusterClock {
    private volatile long offsetMillis;

    public long nowMillis() { return System.currentTimeMillis() + offsetMillis; }

    public Instant now() { return Instant.ofEpochMilli(nowMillis()); }

    public long offsetMillis() { return offsetMillis; }

    public void adjust(long deltaMillis) { offsetMillis += deltaMillis; }
}
