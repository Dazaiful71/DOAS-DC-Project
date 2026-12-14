package com.auction.system.ai;

import com.auction.system.cluster.ElectionService;
import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.domain.ClusterEvent;
import com.auction.system.repo.ClusterEventRepository;
import com.auction.system.service.FraudService;
import com.auction.system.service.StatsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.auction.system.ai.Schemas.fn;
import static com.auction.system.ai.Schemas.integer;
import static com.auction.system.ai.Schemas.list;
import static com.auction.system.ai.Schemas.obj;
import static com.auction.system.ai.Schemas.str;

/**
 * Ops copilot for admins: answers questions about the cluster and marketplace by calling read-only
 * tools over live state (membership, elections, 2PC log, events, stats, fraud flags).
 */
@Service
@RequiredArgsConstructor
public class CopilotService {
    private static final ArrayNode TOOLS = list(
            fn("get_cluster_status", "Live view of every node: alive, leader, epoch, Lamport clock, clock offset, RTT, uptime, sockets, bids served.", null),
            fn("get_recent_events", "Recent cluster events (elections, coordinator changes, failures, clock syncs, 2PC outcomes).", obj(
                    "?type", str("optional event type filter, e.g. ELECTION_STARTED, COORDINATOR, NODE_DOWN, CLOCK_SYNC, TWO_PC_COMMIT, TWO_PC_ABORT"),
                    "?limit", integer("max events, default 25"))),
            fn("get_transactions", "Recent two-phase-commit auction settlements with votes and decisions.", obj(
                    "?limit", integer("max entries, default 15"))),
            fn("get_platform_stats", "Marketplace KPIs: live auctions, bids, GMV, escrow, disputes, fraud flags.", null),
            fn("get_fraud_flags", "Open trust & safety flags with scores and reasons.", null));

    private final GeminiClient gemini;
    private final ElectionService election;
    private final TwoPhaseCommitService twoPc;
    private final ClusterEventRepository events;
    private final StatsService stats;
    private final FraudService fraud;
    private final ObjectMapper mapper;

    public Map<String, Object> ask(String question) {
        Map<String, Object> out = new LinkedHashMap<>();
        var run = gemini.runTools(
                "You are the on-call SRE copilot for DOAS, a distributed auction platform: several Spring Boot nodes talking over Java RMI, "
                + "Bully and Ring leader election with a Redis lease and fencing epochs, Lamport clocks for event ordering, Berkeley sync "
                + "for physical clock offsets, and two-phase commit to settle auctions. Use the tools to look at live state before "
                + "answering. Answer in short Markdown (no LaTeX or math notation): lead with the direct answer, then the evidence (node ids, epochs, times). "
                + "If something looks unhealthy, say what to do next.",
                question, TOOLS, this::tool, 6, true);
        if (run.isPresent() && run.get().text() != null && !run.get().text().isBlank()) {
            out.put("answer", run.get().text());
            out.put("source", "gemini");
            out.put("toolCalls", run.get().calls().stream().map(c -> Map.of("name", c.name(), "args", c.args())).toList());
            return out;
        }
        out.put("answer", fallback());
        out.put("source", "rules");
        out.put("toolCalls", List.of(Map.of("name", "get_cluster_status"), Map.of("name", "get_recent_events")));
        return out;
    }

    private JsonNode tool(String name, JsonNode args) {
        Object result = switch (name) {
            case "get_cluster_status" -> election.view();
            case "get_recent_events" -> {
                int limit = Math.min(60, args.path("limit").asInt(25) <= 0 ? 25 : args.path("limit").asInt(25));
                String type = args.path("type").asText("");
                List<ClusterEvent> list = type.isBlank() ? events.findAllByOrderByIdDesc(PageRequest.of(0, limit))
                        : events.findByTypeOrderByIdDesc(type, PageRequest.of(0, limit));
                yield list.stream().map(e -> Map.of("type", e.getType(), "node", e.getNodeId(), "epoch", e.getEpoch(),
                        "lamport", e.getLamport(), "detail", e.getDetail() == null ? "" : e.getDetail(), "at", e.getCreatedAt().toString())).toList();
            }
            case "get_transactions" -> twoPc.recent(Math.min(40, args.path("limit").asInt(15) <= 0 ? 15 : args.path("limit").asInt(15)));
            case "get_platform_stats" -> stats.adminStats();
            case "get_fraud_flags" -> fraud.list().stream().filter(f -> f.status().equals("OPEN")).limit(15).toList();
            default -> Map.of("error", "unknown tool " + name);
        };
        return mapper.valueToTree(result);
    }

    @SuppressWarnings("unchecked")
    private String fallback() {
        Map<String, Object> v = election.view();
        List<Map<String, Object>> nodes = (List<Map<String, Object>>) v.getOrDefault("nodes", List.of());
        List<String> down = new ArrayList<>();
        for (Map<String, Object> n : nodes) if (!Boolean.TRUE.equals(n.get("alive"))) down.add(String.valueOf(n.get("id")));
        StringBuilder sb = new StringBuilder();
        sb.append("**Leader:** node ").append(election.leaderId()).append(" (epoch ").append(election.epoch()).append(")\n\n");
        sb.append("**Nodes:** ").append(nodes.size()).append(" known, ").append(down.isEmpty() ? "all alive" : "down: " + String.join(", ", down)).append("\n\n");
        sb.append("**Recent events:**\n");
        events.findAllByOrderByIdDesc(PageRequest.of(0, 6)).forEach(e ->
                sb.append("- `").append(e.getType()).append("` node ").append(e.getNodeId()).append(": ").append(e.getDetail()).append("\n"));
        sb.append("\n_AI is unavailable, so this is a rule-based summary._");
        return sb.toString();
    }
}
