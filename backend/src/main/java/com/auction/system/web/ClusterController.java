package com.auction.system.web;

import com.auction.system.cluster.ElectionService;
import com.auction.system.cluster.LamportClock;
import com.auction.system.cluster.NodeState;
import com.auction.system.cluster.PeerDirectory;
import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.ClusterEvent;
import com.auction.system.domain.TxLogEntry;
import com.auction.system.repo.ClusterEventRepository;
import com.auction.system.service.StatsService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Public, read-only glimpses of the cluster and marketplace, used on the landing page and status bar. */
@RestController
@RequiredArgsConstructor
public class ClusterController {
    private final ElectionService election;
    private final NodeState node;
    private final LamportClock lamport;
    private final StatsService stats;
    private final ClusterEventRepository clusterEvents;
    private final TwoPhaseCommitService twoPc;
    private final PeerDirectory peers;
    private final StringRedisTemplate redis;

    /** How long a visitor-triggered crash lasts, and how long the whole site waits before allowing another. */
    static final int CRASH_SECONDS = 20;
    static final int CRASH_COOLDOWN_SECONDS = 45;

    @GetMapping("/api/cluster/summary")
    @SuppressWarnings("unchecked")
    public Map<String, Object> summary() {
        Map<String, Object> view = election.view();
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) view.getOrDefault("nodes", List.of());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("servedBy", node.id());
        m.put("leaderId", election.leaderId());
        m.put("epoch", election.epoch());
        m.put("lamport", lamport.get());
        m.put("electing", election.isElecting());
        m.put("nodes", nodes.stream().map(n -> Map.of("id", n.get("id"), "alive", n.get("alive"), "leader", n.get("leader"))).toList());
        return m;
    }

    /** Everything the public cluster page draws: per-node state, recent coordination events and 2PC log. */
    @GetMapping("/api/cluster/live")
    public Map<String, Object> live() {
        Map<String, Object> m = new LinkedHashMap<>(election.view());
        m.remove("lease");
        m.put("servedBy", node.id());
        m.put("events", clusterEvents.findAllByOrderByIdDesc(PageRequest.of(0, 40)).stream().map(ClusterController::event).toList());
        m.put("transactions", twoPc.recent(12).stream().map(ClusterController::tx).toList());
        Long ttl = redis.getExpire("doas:chaos:cooldown");
        m.put("crashCooldownSeconds", ttl == null || ttl < 0 ? 0 : ttl);
        return m;
    }

    /**
     * Lets any visitor crash one node for {@value #CRASH_SECONDS} seconds to watch failover. One crash
     * at a time for the whole site, so the cluster always keeps a majority of healthy nodes.
     */
    @PostMapping("/api/cluster/nodes/{id}/crash")
    public Map<String, Object> crash(@PathVariable int id) {
        if (id != node.id() && !peers.peerIds().contains(id)) throw ApiException.notFound("Node");
        Boolean free = redis.opsForValue().setIfAbsent("doas:chaos:cooldown", String.valueOf(id), Duration.ofSeconds(CRASH_COOLDOWN_SECONDS));
        if (!Boolean.TRUE.equals(free)) {
            Long ttl = redis.getExpire("doas:chaos:cooldown");
            throw ApiException.conflict("COOLDOWN", "Someone just crashed a node. Try again in " + (ttl == null ? CRASH_COOLDOWN_SECONDS : ttl) + " s.");
        }
        if (id == node.id()) {
            election.simulateFailure(CRASH_SECONDS);
        } else if (peers.call(id, 2000, n -> n.simulateFailure(CRASH_SECONDS, lamport.tick())).isEmpty()) {
            redis.delete("doas:chaos:cooldown");
            throw ApiException.unavailable("UNREACHABLE", "Node " + id + " is already down");
        }
        return Map.of("node", id, "downForSeconds", CRASH_SECONDS);
    }

    private static Map<String, Object> event(ClusterEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.getId());
        m.put("type", e.getType());
        m.put("nodeId", e.getNodeId());
        m.put("epoch", e.getEpoch());
        m.put("lamport", e.getLamport());
        m.put("detail", e.getDetail());
        m.put("createdAt", e.getCreatedAt());
        return m;
    }

    private static Map<String, Object> tx(TxLogEntry t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("txId", t.getTxId());
        m.put("auctionId", t.getAuctionId());
        m.put("coordinatorId", t.getCoordinatorId());
        m.put("epoch", t.getEpoch());
        m.put("state", t.getState());
        m.put("votes", t.getVotes());
        m.put("detail", t.getDetail());
        m.put("createdAt", t.getCreatedAt());
        return m;
    }

    @GetMapping("/api/stats/public")
    public Map<String, Object> publicStats() { return stats.publicStats(); }
}
