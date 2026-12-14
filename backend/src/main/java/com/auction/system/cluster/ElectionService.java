package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Leader election for the auction cluster.
 *
 * Bully: a node sends ELECTION to every higher id. Any live higher node answers OK and runs its own
 * election, so the lower node stops and waits for COORDINATOR. If no higher node answers, the node wins.
 * Ring: a token travels the ring of live nodes collecting ids; when it returns to the initiator the
 * highest id is elected.
 *
 * Either way the winner takes a fresh, globally monotonic epoch and a Redis lease. Announcements
 * with an older epoch are rejected, and coordinator-only work runs only while the lease is held,
 * so a stale or partitioned leader can never act ("split brain" is fenced off).
 */
@Slf4j
@Service
public class ElectionService {

    public record PeerStatus(int id, boolean alive, long lastSeenMillis, long rttMillis, ClusterNode.Pong pong) {}

    private final AppProperties.Cluster cfg;
    private final PeerDirectory peers;
    private final LeaderLease lease;
    private final LamportClock lamport;
    private final ClusterEvents events;
    private final NodeState node;
    private final ClusterClock clusterClock;
    private final int self;

    private final ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicBoolean electing = new AtomicBoolean(false);
    private final Map<Integer, PeerStatus> peerStatus = new ConcurrentHashMap<>();

    private volatile int leaderId = -1;
    private volatile long epoch = 0;
    private volatile int leaderMisses = 0;
    private volatile String lastAlgorithm = "BULLY";
    private volatile long electingSince = 0;

    public ElectionService(AppProperties props, PeerDirectory peers, LeaderLease lease, LamportClock lamport,
                           ClusterEvents events, NodeState node, ClusterClock clusterClock) {
        this.cfg = props.cluster();
        this.peers = peers;
        this.lease = lease;
        this.lamport = lamport;
        this.events = events;
        this.node = node;
        this.clusterClock = clusterClock;
        this.self = props.node().id();
    }

    // ---------------------------------------------------------------- lifecycle & failure detection

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        events.record("NODE_STARTED", epoch, "Node " + self + " joined the cluster");
        exec.submit(() -> {
            sleep(1500);
            discoverOrElect();
        });
    }

    private void discoverOrElect() {
        pingAll();
        Optional<PeerStatus> best = peerStatus.values().stream()
                .filter(PeerStatus::alive)
                .filter(p -> p.pong().leaderId() > 0)
                .max(Comparator.comparingLong(p -> p.pong().epoch()));
        if (best.isPresent() && best.get().pong().epoch() > epoch) {
            adopt(best.get().pong().leaderId(), best.get().pong().epoch(), "discovered via heartbeat");
        } else {
            startBully("startup: no coordinator found");
        }
    }

    @Scheduled(fixedDelayString = "${app.cluster.heartbeat-ms}", initialDelay = 4000)
    public void heartbeat() {
        if (node.isFailed()) {
            if (leaderId == self) stepDown("simulated failure");
            return;
        }
        pingAll();
        if (electing.get() && System.currentTimeMillis() - electingSince > cfg.electionTimeoutMs() * 4) {
            electing.set(false); // watchdog for a ring token that was lost with a crashed node
        }
        if (leaderId == self) {
            if (!lease.renew(self, epoch, cfg.leaderLeaseMs())) {
                stepDown("lost leader lease (lease held by " + lease.current() + ")");
                startBullyAsync("lease lost");
            }
            return;
        }
        if (leaderId <= 0) {
            if (!electing.get()) startBullyAsync("no coordinator");
            return;
        }
        PeerStatus ls = peerStatus.get(leaderId);
        if (ls == null || !ls.alive()) {
            leaderMisses++;
            if (leaderMisses >= cfg.heartbeatMisses()) {
                events.record("LEADER_FAILURE_DETECTED", epoch,
                        "Node " + self + " missed " + leaderMisses + " heartbeats from coordinator " + leaderId);
                leaderId = -1;
                leaderMisses = 0;
                startBullyAsync("coordinator unreachable");
            }
        } else {
            leaderMisses = 0;
        }
    }

    private void pingAll() {
        List<CompletableFuture<Void>> fs = new ArrayList<>();
        for (int id : peers.peerIds()) {
            fs.add(CompletableFuture.runAsync(() -> {
                long t0 = System.nanoTime();
                Optional<ClusterNode.Pong> pong = peers.call(id, 1200, n -> n.ping(self, lamport.tick(), epoch, leaderId));
                long rtt = (System.nanoTime() - t0) / 1_000_000;
                PeerStatus prev = peerStatus.get(id);
                if (pong.isPresent()) {
                    ClusterNode.Pong p = pong.get();
                    lamport.onReceive(p.lamport());
                    if (prev != null && !prev.alive()) {
                        events.record("NODE_RECOVERED", epoch, "Node " + id + " is reachable again");
                    }
                    peerStatus.put(id, new PeerStatus(id, true, System.currentTimeMillis(), rtt, p));
                    if (p.leaderId() > 0 && p.epoch() > epoch) adopt(p.leaderId(), p.epoch(), "learned from node " + id);
                } else {
                    if (prev != null && prev.alive()) {
                        events.record("NODE_UNREACHABLE", epoch, "Node " + self + " lost contact with node " + id);
                    }
                    peerStatus.put(id, new PeerStatus(id, false, prev == null ? 0 : prev.lastSeenMillis(), -1,
                            prev == null ? null : prev.pong()));
                }
            }, exec));
        }
        fs.forEach(CompletableFuture::join);
    }

    // ---------------------------------------------------------------- Bully algorithm

    public void startBullyAsync(String reason) { exec.submit(() -> startBully(reason)); }

    public void startBully(String reason) {
        if (node.isFailed()) return;
        if (!electing.compareAndSet(false, true)) return;
        electingSince = System.currentTimeMillis();
        lastAlgorithm = "BULLY";
        try {
            for (int attempt = 1; attempt <= 3; attempt++) {
                long startEpoch = epoch;
                events.record("ELECTION_STARTED", epoch, "Bully election by node " + self + " (" + reason + ")");
                List<Integer> higher = peers.peerIds().stream().filter(id -> id > self).toList();
                List<CompletableFuture<Boolean>> answers = higher.stream()
                        .map(id -> CompletableFuture.supplyAsync(() -> peers
                                .call(id, cfg.electionTimeoutMs(), n -> n.election(self, lamport.tick()))
                                .map(a -> { lamport.onReceive(a.lamport()); return a.ok(); })
                                .orElse(false), exec))
                        .toList();
                boolean higherAlive = answers.stream().map(CompletableFuture::join).anyMatch(Boolean::booleanValue);
                if (!higherAlive) {
                    becomeLeader("Bully");
                    return;
                }
                // A higher node took over; wait for its COORDINATOR message.
                long deadline = System.currentTimeMillis() + cfg.electionTimeoutMs() * 2;
                while (System.currentTimeMillis() < deadline) {
                    if (epoch > startEpoch && leaderId > 0) return;
                    sleep(100);
                }
                reason = "no COORDINATOR after OK (attempt " + attempt + ")";
            }
        } finally {
            electing.set(false);
        }
    }

    public ClusterNode.Ack onElection(int fromId) {
        boolean iAmHigher = self > fromId;
        if (iAmHigher) {
            if (isLeaderWithLease()) {
                // Already the coordinator: just remind the caller instead of churning epochs.
                long e = epoch;
                exec.submit(() -> peers.call(fromId, cfg.electionTimeoutMs(), n -> n.coordinator(self, e, lamport.tick())));
            } else {
                startBullyAsync("ELECTION received from node " + fromId);
            }
        }
        return new ClusterNode.Ack(self, lamport.tick(), iAmHigher);
    }

    // ---------------------------------------------------------------- Ring algorithm

    public void startRing(String reason) {
        if (node.isFailed()) return;
        if (!electing.compareAndSet(false, true)) return;
        electingSince = System.currentTimeMillis();
        lastAlgorithm = "RING";
        String electionId = UUID.randomUUID().toString().substring(0, 8);
        events.record("ELECTION_STARTED", epoch, "Ring election " + electionId + " by node " + self + " (" + reason + ")");
        ClusterNode.RingToken token = new ClusterNode.RingToken(electionId, self, List.of(self), lamport.tick());
        exec.submit(() -> forwardToken(token));
    }

    public ClusterNode.Ack onRingToken(ClusterNode.RingToken token) {
        exec.submit(() -> {
            if (token.initiatorId() == self) {
                int elected = token.participants().stream().max(Integer::compare).orElse(self);
                events.record("RING_COMPLETE", epoch, "Ring " + token.electionId() + " visited " + token.participants()
                        + "; electing node " + elected);
                if (elected == self) {
                    becomeLeader("Ring");
                    electing.set(false);
                } else if (peers.call(elected, cfg.electionTimeoutMs(),
                        n -> n.ringElected(elected, token.electionId(), lamport.tick())).isEmpty()) {
                    electing.set(false);
                    startBully("ring winner " + elected + " unreachable");
                }
            } else if (token.participants().contains(self)) {
                // Initiator died mid-round: restart from here.
                startRing("ring token orphaned");
            } else {
                List<Integer> next = new ArrayList<>(token.participants());
                next.add(self);
                forwardToken(new ClusterNode.RingToken(token.electionId(), token.initiatorId(), next, lamport.tick()));
            }
        });
        return new ClusterNode.Ack(self, lamport.tick(), true);
    }

    private void forwardToken(ClusterNode.RingToken token) {
        List<Integer> ring = new ArrayList<>(peers.peerIds());
        ring.add(self);
        ring.sort(Integer::compare);
        int idx = ring.indexOf(self);
        for (int step = 1; step < ring.size(); step++) {
            int succ = ring.get((idx + step) % ring.size());
            if (peers.call(succ, cfg.electionTimeoutMs(), n -> n.ringToken(token)).isPresent()) return;
        }
        // Nobody else alive: the token can only come back to us.
        if (token.initiatorId() == self) {
            becomeLeader("Ring (sole survivor)");
            electing.set(false);
        }
    }

    public ClusterNode.Ack onRingElected(int electedId) {
        if (electedId == self) exec.submit(() -> {
            becomeLeader("Ring");
            electing.set(false);
        });
        return new ClusterNode.Ack(self, lamport.tick(), electedId == self);
    }

    // ---------------------------------------------------------------- leadership

    private synchronized void becomeLeader(String algorithm) {
        if (node.isFailed()) return;
        long newEpoch = lease.nextEpoch();
        lease.claim(self, newEpoch, cfg.leaderLeaseMs());
        epoch = newEpoch;
        leaderId = self;
        leaderMisses = 0;
        events.record("LEADER_ELECTED", newEpoch, "Node " + self + " is coordinator (" + algorithm + ", epoch " + newEpoch + ")");
        for (int id : peers.peerIds()) {
            exec.submit(() -> peers.call(id, cfg.electionTimeoutMs(), n -> n.coordinator(self, newEpoch, lamport.tick())));
        }
    }

    public ClusterNode.Ack onCoordinator(int newLeader, long newEpoch) {
        if (newEpoch < epoch) {
            events.record("STALE_COORDINATOR_REJECTED", epoch,
                    "Rejected node " + newLeader + " (epoch " + newEpoch + " < " + epoch + ")");
            return new ClusterNode.Ack(self, lamport.tick(), false);
        }
        adopt(newLeader, newEpoch, "COORDINATOR message");
        return new ClusterNode.Ack(self, lamport.tick(), true);
    }

    private synchronized void adopt(int newLeader, long newEpoch, String how) {
        if (newEpoch < epoch || (newEpoch == epoch && newLeader == leaderId)) return;
        boolean wasLeader = leaderId == self && newLeader != self;
        leaderId = newLeader;
        epoch = newEpoch;
        leaderMisses = 0;
        if (wasLeader) events.record("LEADER_STEPPED_DOWN", newEpoch, "Node " + self + " yields to node " + newLeader);
        // Bully recovery rule: a live higher-id node takes leadership back from a lower one.
        if (newLeader < self && !node.isFailed()) startBullyAsync("recovered higher node reclaims leadership");
    }

    private synchronized void stepDown(String reason) {
        if (leaderId == self) {
            leaderId = -1;
            events.record("LEADER_STEPPED_DOWN", epoch, "Node " + self + ": " + reason);
        }
    }

    public ClusterNode.Ack simulateFailure(int seconds) {
        int s = Math.max(5, Math.min(seconds, 300));
        events.record("FAILURE_INJECTED", epoch, "Node " + self + " goes dark for " + s + "s (simulated crash)");
        node.failFor(s);
        stepDown("simulated failure");
        return new ClusterNode.Ack(self, lamport.tick(), true);
    }

    // ---------------------------------------------------------------- queries

    /** True only for the elected leader that still holds the Redis lease for its epoch. */
    public boolean isLeaderWithLease() {
        return !node.isFailed() && leaderId == self && lease.holds(self, epoch);
    }

    public int leaderId() { return leaderId; }
    public long epoch() { return epoch; }
    public boolean isElecting() { return electing.get(); }
    public String lastAlgorithm() { return lastAlgorithm; }

    public List<Integer> alivePeerIds() {
        return peerStatus.values().stream().filter(PeerStatus::alive).map(PeerStatus::id).sorted().toList();
    }

    public Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nodeId", self);
        m.put("leaderId", leaderId);
        m.put("epoch", epoch);
        m.put("electing", electing.get());
        m.put("algorithm", lastAlgorithm);
        m.put("lease", lease.current());
        m.put("lamport", lamport.get());
        m.put("clockOffsetMillis", clusterClock.offsetMillis());
        m.put("clusterTime", clusterClock.now().toString());
        List<Map<String, Object>> nodes = new ArrayList<>();
        nodes.add(nodeView(self, true, 0, new ClusterNode.Pong(self, lamport.get(), epoch, leaderId,
                clusterClock.nowMillis(), clusterClock.offsetMillis(), node.startedAt(), node.wsSessions(), node.bidsServed()),
                node.isFailed()));
        for (int id : peers.peerIds()) {
            PeerStatus ps = peerStatus.get(id);
            nodes.add(nodeView(id, ps != null && ps.alive(), ps == null ? -1 : ps.rttMillis(), ps == null ? null : ps.pong(), false));
        }
        nodes.sort(Comparator.comparingInt(x -> (Integer) x.get("id")));
        m.put("nodes", nodes);
        return m;
    }

    private Map<String, Object> nodeView(int id, boolean alive, long rtt, ClusterNode.Pong p, boolean failed) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("id", id);
        n.put("self", id == self);
        n.put("alive", alive && !failed);
        n.put("leader", id == leaderId);
        n.put("rttMillis", rtt);
        if (p != null) {
            n.put("lamport", p.lamport());
            n.put("epoch", p.epoch());
            n.put("seesLeader", p.leaderId());
            n.put("clockOffsetMillis", p.clockOffsetMillis());
            n.put("uptimeSeconds", (System.currentTimeMillis() - p.startedAtMillis()) / 1000);
            n.put("wsSessions", p.wsSessions());
            n.put("bidsServed", p.bidsServed());
        }
        return n;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
