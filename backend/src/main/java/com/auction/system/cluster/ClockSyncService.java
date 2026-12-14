package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Berkeley algorithm on physical clocks, run by the coordinator:
 * 1. read every node's cluster time, correcting for network delay with Cristian's RTT/2 estimate;
 * 2. average the differences (ignoring samples with a slow round trip);
 * 3. send each node the correction that moves it to the average.
 * Lamport clocks are deliberately not touched: logical time must never be averaged or moved back.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClockSyncService {
    private static final long MAX_RTT_MS = 500;

    private final AppProperties props;
    private final PeerDirectory peers;
    private final ElectionService election;
    private final ClusterClock clock;
    private final LamportClock lamport;
    private final ClusterEvents events;

    @Scheduled(fixedDelayString = "${app.cluster.clock-sync-ms}", initialDelay = 15000)
    public void scheduled() {
        if (election.isLeaderWithLease()) synchronize();
    }

    public Map<String, Object> synchronize() {
        int self = props.node().id();
        Map<Integer, Long> diffs = new LinkedHashMap<>();
        diffs.put(self, 0L);
        Map<Integer, Long> rtts = new LinkedHashMap<>();
        for (int id : election.alivePeerIds()) {
            long t0 = System.nanoTime();
            Optional<ClusterNode.Pong> p = peers.call(id, 1000, n -> n.clockRead(self, lamport.tick()));
            long rtt = (System.nanoTime() - t0) / 1_000_000;
            if (p.isEmpty() || rtt > MAX_RTT_MS) continue;
            lamport.onReceive(p.get().lamport());
            long estimate = p.get().clusterTimeMillis() + rtt / 2;
            diffs.put(id, estimate - clock.nowMillis());
            rtts.put(id, rtt);
        }
        long avg = Math.round(diffs.values().stream().mapToLong(Long::longValue).average().orElse(0));
        Map<Integer, Long> corrections = new LinkedHashMap<>();
        for (Map.Entry<Integer, Long> e : diffs.entrySet()) {
            long delta = avg - e.getValue();
            corrections.put(e.getKey(), delta);
            if (e.getKey() == self) {
                clock.adjust(delta);
            } else {
                peers.call(e.getKey(), 1000, n -> n.clockAdjust(self, delta, lamport.tick()));
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("measuredOffsetsMs", diffs);
        result.put("roundTripMs", rtts);
        result.put("averageMs", avg);
        result.put("correctionsMs", corrections);
        events.record("CLOCK_SYNC", election.epoch(), "Berkeley sync over " + diffs.size()
                + " nodes, offsets " + diffs + " ms, corrections " + corrections + " ms");
        return result;
    }
}
