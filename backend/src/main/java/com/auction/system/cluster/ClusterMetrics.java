package com.auction.system.cluster;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Prometheus metrics for the distributed core, scraped from /actuator/prometheus on every node.
 * Everything is tagged with the node id by the registry's common tags, so dashboards can compare nodes.
 */
@Component
public class ClusterMetrics {
    private final MeterRegistry registry;

    public ClusterMetrics(MeterRegistry registry, NodeState node, LamportClock lamport,
                          @Lazy ElectionService election, @Lazy TwoPhaseCommitService twoPc) {
        this.registry = registry;
        Gauge.builder("doas_is_leader", () -> election.isLeaderWithLease() ? 1 : 0)
                .description("1 while this node is the elected leader holding the lease").register(registry);
        Gauge.builder("doas_leader_id", election::leaderId).description("Leader this node believes in").register(registry);
        Gauge.builder("doas_epoch", election::epoch).description("Election epoch this node is in").register(registry);
        Gauge.builder("doas_peers_alive", () -> election.alivePeerIds().size())
                .description("Peers answering heartbeats").register(registry);
        Gauge.builder("doas_lamport_clock", lamport::get).description("Lamport logical clock").register(registry);
        Gauge.builder("doas_ws_sessions", node::wsSessions).description("Open WebSocket sessions").register(registry);
        Gauge.builder("doas_node_failed", () -> node.isFailed() ? 1 : 0)
                .description("1 while a simulated crash is injected").register(registry);
        Gauge.builder("doas_frozen_auctions", twoPc::frozenCount)
                .description("Auctions frozen by an open 2PC prepare").register(registry);
    }

    /** One placeBid/buyNow call: outcome is "accepted" or the error code. */
    public void bid(String outcome, int placed, long nanos) {
        Timer.builder("doas_bid_latency").description("Time to place a bid, lock to commit")
                .tag("outcome", outcome).publishPercentileHistogram().register(registry)
                .record(Duration.ofNanos(nanos));
        if (placed > 0) Counter.builder("doas_bids").description("Bids written").register(registry).increment(placed);
    }

    public void lockWait(boolean acquired, long nanos) {
        Timer.builder("doas_lock_wait").description("Time spent waiting for a Redis auction lock")
                .tag("acquired", String.valueOf(acquired)).publishPercentileHistogram().register(registry)
                .record(Duration.ofNanos(nanos));
    }

    public void twoPhaseCommit(String decision, long nanos) {
        Timer.builder("doas_two_pc").description("Duration of one auction-close two-phase commit")
                .tag("decision", decision).register(registry).record(Duration.ofNanos(nanos));
    }

    /** Every cluster event (election, failover, clock sync, 2PC outcome, recovery) becomes a counter. */
    public void event(String type) {
        Counter.builder("doas_cluster_events").description("Coordination events by type")
                .tag("type", type).register(registry).increment();
    }
}
