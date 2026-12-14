package com.auction.system.web;

import com.auction.system.cluster.ElectionService;
import com.auction.system.cluster.LamportClock;
import com.auction.system.cluster.NodeState;
import com.auction.system.service.StatsService;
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

    @GetMapping("/api/stats/public")
    public Map<String, Object> publicStats() { return stats.publicStats(); }
}
