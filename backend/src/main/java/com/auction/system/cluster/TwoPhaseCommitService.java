package com.auction.system.cluster;

import com.auction.system.config.AppProperties;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.TxLogEntry;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.TxLogRepository;
import com.auction.system.service.SettlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Two-phase commit for closing an auction across the cluster.
 *
 * Phase 1 (PREPARE): every live node freezes the auction (new bids are refused with AUCTION_CLOSING)
 * and votes YES once no bid on it is still in flight on that node. Phase 2: if all voted YES the
 * coordinator settles the auction (winner, reserve check, escrow, order) in one DB transaction,
 * logs COMMITTED and tells everyone to commit; otherwise it logs ABORTED and everyone unfreezes.
 * Participants that never hear a decision consult the durable decision log (termination protocol)
 * and presume abort when the coordinator died mid-protocol.
 */
@Slf4j
@Service
public class TwoPhaseCommitService {

    private record Frozen(String txId, UUID auctionId, int coordinatorId, long since) {}

    private final AppProperties props;
    private final PeerDirectory peers;
    private final ElectionService election;
    private final LamportClock lamport;
    private final ClusterClock clock;
    private final ClusterEvents events;
    private final TxLogRepository txLog;
    private final AuctionRepository auctions;
    private final SettlementService settlement;
    private final ClusterMetrics metrics;
    private final int self;

    private final Map<String, Frozen> frozenByTx = new ConcurrentHashMap<>();
    private final Map<UUID, String> frozenAuctions = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> inFlight = new ConcurrentHashMap<>();
    private final ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor();

    public TwoPhaseCommitService(AppProperties props, PeerDirectory peers, ElectionService election, LamportClock lamport,
                                 ClusterClock clock, ClusterEvents events, TxLogRepository txLog,
                                 AuctionRepository auctions, @Lazy SettlementService settlement, ClusterMetrics metrics) {
        this.props = props;
        this.peers = peers;
        this.election = election;
        this.lamport = lamport;
        this.clock = clock;
        this.events = events;
        this.txLog = txLog;
        this.auctions = auctions;
        this.settlement = settlement;
        this.metrics = metrics;
        this.self = props.node().id();
    }

    // ---------------------------------------------------------------- bid path hooks

    public boolean isFrozen(UUID auctionId) { return frozenAuctions.containsKey(auctionId); }

    public int frozenCount() { return frozenAuctions.size(); }

    public void bidStarted(UUID auctionId) { inFlight.computeIfAbsent(auctionId, k -> new AtomicInteger()).incrementAndGet(); }

    public void bidFinished(UUID auctionId) {
        AtomicInteger c = inFlight.get(auctionId);
        if (c != null && c.decrementAndGet() <= 0) inFlight.remove(auctionId, c);
    }

    // ---------------------------------------------------------------- coordinator

    @Scheduled(fixedDelayString = "${app.cluster.settlement-ms}", initialDelay = 8000)
    public void closeExpiredAuctions() {
        if (!election.isLeaderWithLease()) return;
        List<Auction> due = auctions.findByStatusAndEndTimeBefore(AuctionStatus.ACTIVE, clock.now());
        for (Auction a : due.stream().limit(25).toList()) {
            try {
                closeAuction(a.getId(), "deadline reached");
            } catch (Exception e) {
                log.warn("Settlement of {} failed: {}", a.getId(), e.getMessage());
            }
        }
    }

    /** Runs 2PC to close one auction. Returns the decision (COMMITTED or ABORTED). */
    public String closeAuction(UUID auctionId, String reason) {
        long started = System.nanoTime();
        long epoch = election.epoch();
        String txId = "tx-" + UUID.randomUUID().toString().substring(0, 13);
        List<Integer> participants = new ArrayList<>();
        participants.add(self);
        participants.addAll(election.alivePeerIds());

        TxLogEntry entry = new TxLogEntry();
        entry.setTxId(txId);
        entry.setAuctionId(auctionId);
        entry.setCoordinatorId(self);
        entry.setEpoch(epoch);
        entry.setState("PREPARING");
        entry.setParticipants(participants);
        entry.setDetail(reason);
        txLog.save(entry);

        // Phase 1: collect votes in parallel.
        Map<Integer, CompletableFuture<ClusterNode.Vote>> pending = new LinkedHashMap<>();
        for (int id : participants) {
            if (id == self) {
                pending.put(id, CompletableFuture.supplyAsync(() -> prepareLocal(txId, auctionId, self, epoch), exec));
            } else {
                pending.put(id, CompletableFuture.supplyAsync(() -> peers
                        .call(id, props.cluster().twoPcTimeoutMs(), n -> n.prepare(txId, auctionId, self, epoch, lamport.tick()))
                        .orElse(new ClusterNode.Vote(id, 0, false, "timeout")), exec));
            }
        }
        Map<String, String> votes = new LinkedHashMap<>();
        boolean allYes = true;
        for (Map.Entry<Integer, CompletableFuture<ClusterNode.Vote>> e : pending.entrySet()) {
            ClusterNode.Vote v = e.getValue().join();
            lamport.onReceive(v.lamport());
            votes.put(String.valueOf(e.getKey()), v.yes() ? "YES" : "NO: " + v.reason());
            allYes &= v.yes();
        }
        entry.setVotes(votes);

        // Phase 2: decide, make the decision durable, then broadcast it.
        String decision;
        if (allYes && election.isLeaderWithLease()) {
            try {
                String outcome = settlement.settle(auctionId, txId);
                decision = "COMMITTED";
                entry.setDetail(reason + " -> " + outcome);
            } catch (Exception ex) {
                decision = "ABORTED";
                entry.setDetail(reason + " -> settlement failed: " + ex.getMessage());
            }
        } else {
            decision = "ABORTED";
            entry.setDetail(reason + (allYes ? " -> lost leader lease" : " -> a participant voted NO"));
        }
        entry.setState(decision);
        entry.setDecidedAt(Instant.now());
        txLog.save(entry);

        final boolean commit = decision.equals("COMMITTED");
        for (int id : participants) {
            if (id == self) {
                unfreeze(txId);
            } else {
                exec.submit(() -> peers.call(id, props.cluster().twoPcTimeoutMs(),
                        n -> commit ? n.commit(txId, lamport.tick()) : n.abort(txId, lamport.tick())));
            }
        }
        metrics.twoPhaseCommit(decision, System.nanoTime() - started);
        events.record(commit ? "TWO_PC_COMMIT" : "TWO_PC_ABORT", epoch,
                txId + " auction " + auctionId.toString().substring(0, 8) + " votes " + votes);
        return decision;
    }

    // ---------------------------------------------------------------- participant

    public ClusterNode.Vote prepareLocal(String txId, UUID auctionId, int coordinatorId, long coordinatorEpoch) {
        if (coordinatorEpoch < election.epoch()) {
            return new ClusterNode.Vote(self, lamport.tick(), false, "stale coordinator epoch " + coordinatorEpoch);
        }
        frozenByTx.put(txId, new Frozen(txId, auctionId, coordinatorId, System.currentTimeMillis()));
        frozenAuctions.put(auctionId, txId);
        long deadline = System.currentTimeMillis() + 800;
        while (inFlightCount(auctionId) > 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        int busy = inFlightCount(auctionId);
        if (busy > 0) {
            unfreeze(txId);
            return new ClusterNode.Vote(self, lamport.tick(), false, busy + " bid(s) still in flight");
        }
        return new ClusterNode.Vote(self, lamport.tick(), true, "ok");
    }

    private int inFlightCount(UUID auctionId) {
        AtomicInteger c = inFlight.get(auctionId);
        return c == null ? 0 : c.get();
    }

    public ClusterNode.Ack commitLocal(String txId) {
        unfreeze(txId);
        return new ClusterNode.Ack(self, lamport.tick(), true);
    }

    public ClusterNode.Ack abortLocal(String txId) {
        unfreeze(txId);
        return new ClusterNode.Ack(self, lamport.tick(), true);
    }

    private void unfreeze(String txId) {
        Frozen f = frozenByTx.remove(txId);
        if (f != null) frozenAuctions.remove(f.auctionId(), txId);
    }

    /** Termination protocol for participants left blocked by a crashed coordinator. */
    @Scheduled(fixedDelay = 4000, initialDelay = 10000)
    public void recoverBlocked() {
        long now = System.currentTimeMillis();
        for (Frozen f : List.copyOf(frozenByTx.values())) {
            if (now - f.since() < props.cluster().twoPcTimeoutMs() * 2) continue;
            String state = txLog.findByTxId(f.txId()).map(TxLogEntry::getState).orElse("PREPARING");
            if (!state.equals("PREPARING") || now - f.since() > 15_000) {
                unfreeze(f.txId());
                events.record("TWO_PC_RECOVERED", election.epoch(), "Node " + self + " resolved blocked " + f.txId()
                        + " from decision log: " + (state.equals("PREPARING") ? "presumed ABORT" : state));
            }
        }
        if (election.isLeaderWithLease()) {
            for (TxLogEntry stale : txLog.findByStateAndCreatedAtBefore("PREPARING", Instant.now().minusSeconds(30))) {
                stale.setState("ABORTED");
                stale.setDecidedAt(Instant.now());
                stale.setDetail((stale.getDetail() == null ? "" : stale.getDetail()) + " -> coordinator failed, presumed abort");
                txLog.save(stale);
            }
        }
    }

    public List<TxLogEntry> recent(int limit) { return txLog.findAllByOrderByIdDesc(PageRequest.of(0, limit)); }

    public Map<String, Object> participantView() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("frozenAuctions", frozenAuctions.keySet());
        m.put("inFlightBids", inFlight.values().stream().mapToInt(AtomicInteger::get).sum());
        return m;
    }
}
