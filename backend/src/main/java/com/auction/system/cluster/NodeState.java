package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Small shared runtime state for this node (identity, uptime, counters, fault injection). */
@Component
public class NodeState {
    private final int nodeId;
    private final long startedAt = System.currentTimeMillis();
    private final AtomicInteger wsSessions = new AtomicInteger();
    private final AtomicLong bidsServed = new AtomicLong();
    private volatile long failedUntil;

    public NodeState(AppProperties props) { this.nodeId = props.node().id(); }

    public int id() { return nodeId; }
    public long startedAt() { return startedAt; }
    public int wsSessions() { return wsSessions.get(); }
    public void wsOpened() { wsSessions.incrementAndGet(); }
    public void wsClosed() { wsSessions.updateAndGet(v -> Math.max(0, v - 1)); }
    public long bidsServed() { return bidsServed.get(); }
    public void bidServed() { bidsServed.incrementAndGet(); }

    /** While "failed", this node ignores the cluster (simulated crash/partition for demos). */
    public boolean isFailed() { return System.currentTimeMillis() < failedUntil; }
    public void failFor(int seconds) { failedUntil = System.currentTimeMillis() + seconds * 1000L; }
    public long failedUntil() { return failedUntil; }
}
