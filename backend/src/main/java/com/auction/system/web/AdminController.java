package com.auction.system.web;

import com.auction.system.ai.CopilotService;
import com.auction.system.cluster.ClockSyncService;
import com.auction.system.cluster.ElectionService;
import com.auction.system.cluster.LamportClock;
import com.auction.system.cluster.NodeState;
import com.auction.system.cluster.PeerDirectory;
import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.FlagStatus;
import com.auction.system.repo.ClusterEventRepository;
import com.auction.system.security.CurrentUser;
import com.auction.system.service.AuctionService;
import com.auction.system.service.FraudService;
import com.auction.system.service.OrderService;
import com.auction.system.service.StatsService;
import com.auction.system.service.UserService;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Admin console API. Every route here requires ROLE_ADMIN (enforced in SecurityConfig). */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {
    private final ElectionService election;
    private final ClockSyncService clockSync;
    private final TwoPhaseCommitService twoPc;
    private final PeerDirectory peers;
    private final NodeState node;
    private final LamportClock lamport;
    private final ClusterEventRepository events;
    private final StatsService stats;
    private final UserService users;
    private final AuctionService auctions;
    private final FraudService fraud;
    private final OrderService orders;
    private final CopilotService copilot;

    // ---- cluster

    @GetMapping("/cluster")
    public Map<String, Object> cluster() {
        Map<String, Object> m = new LinkedHashMap<>(election.view());
        m.put("servedBy", node.id());
        m.put("participant", twoPc.participantView());
        return m;
    }

    @PostMapping("/cluster/election")
    public Map<String, Object> election(@Valid @RequestBody(required = false) Requests.Election r) {
        String algo = r == null || r.algorithm() == null ? "BULLY" : r.algorithm();
        if (algo.equals("RING")) election.startRing("manual trigger from admin console");
        else election.startBullyAsync("manual trigger from admin console");
        return Map.of("started", algo, "initiator", node.id());
    }

    @PostMapping("/cluster/clock-sync")
    public Map<String, Object> clockSync() {
        if (!election.isLeaderWithLease()) {
            throw ApiException.conflict("NOT_LEADER", "Node " + node.id() + " is not the coordinator; leader is node " + election.leaderId()
                    + ". Retry, the load balancer will route you elsewhere.");
        }
        return clockSync.synchronize();
    }

    @PostMapping("/cluster/nodes/{id}/fail")
    public Map<String, Object> fail(@PathVariable int id, @Valid @RequestBody(required = false) Requests.FailNode r) {
        int seconds = r == null ? 30 : r.seconds();
        if (id == node.id()) {
            election.simulateFailure(seconds);
        } else {
            peers.call(id, 2000, n -> n.simulateFailure(seconds, lamport.tick()))
                    .orElseThrow(() -> ApiException.unavailable("UNREACHABLE", "Node " + id + " is unreachable"));
        }
        return Map.of("node", id, "downForSeconds", seconds);
    }

    @GetMapping("/events")
    public List<?> events(@RequestParam(required = false) String type, @RequestParam(defaultValue = "100") int limit) {
        var page = PageRequest.of(0, Math.min(limit, 500));
        return type == null || type.isBlank() ? events.findAllByOrderByIdDesc(page) : events.findByTypeOrderByIdDesc(type, page);
    }

    @GetMapping("/transactions")
    public List<?> transactions(@RequestParam(defaultValue = "50") int limit) { return twoPc.recent(Math.min(limit, 200)); }

    @GetMapping("/stats")
    public Map<String, Object> stats() { return stats.adminStats(); }

    // ---- users

    @GetMapping("/users")
    public Views.PageView<Views.AdminUserView> users(@RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page) {
        return users.adminList(q, page);
    }

    @PostMapping("/users/{id}/ban")
    public Views.AdminUserView ban(@PathVariable UUID id) { return users.setBanned(id, true, CurrentUser.require().id()); }

    @PostMapping("/users/{id}/unban")
    public Views.AdminUserView unban(@PathVariable UUID id) { return users.setBanned(id, false, CurrentUser.require().id()); }

    @PutMapping("/users/{id}/role")
    public Views.AdminUserView role(@PathVariable UUID id, @Valid @RequestBody Requests.RoleChange r) {
        return users.setRole(id, r.role(), CurrentUser.require().id());
    }

    // ---- listings

    @GetMapping("/moderation")
    public Views.PageView<Views.AuctionView> moderation() { return auctions.moderationQueue(CurrentUser.require()); }

    @PostMapping("/auctions/{id}/moderate")
    public Views.AuctionView moderate(@PathVariable UUID id, @Valid @RequestBody Requests.Moderate r) {
        return auctions.moderate(CurrentUser.require(), id, r.decision(), r.note());
    }

    @PostMapping("/auctions/{id}/end")
    public Views.AuctionView end(@PathVariable UUID id) { return auctions.endNow(CurrentUser.require(), id); }

    // ---- trust & safety

    @GetMapping("/fraud")
    public List<Views.FraudFlagView> fraud() { return fraud.list(); }

    @PostMapping("/fraud/scan")
    public List<Views.FraudFlagView> scan() {
        fraud.sweep();
        return fraud.list();
    }

    @PostMapping("/fraud/{id}/explain")
    public Views.FraudFlagView explain(@PathVariable UUID id) { return fraud.explain(id); }

    @PostMapping("/fraud/{id}/status/{status}")
    public Views.FraudFlagView flagStatus(@PathVariable UUID id, @PathVariable String status) {
        return fraud.setStatus(id, FlagStatus.valueOf(status.toUpperCase(Locale.ROOT)));
    }

    @GetMapping("/disputes")
    public List<Views.OrderView> disputes() { return orders.disputes(CurrentUser.require()); }

    @PostMapping("/orders/{id}/resolve")
    public Views.OrderView resolve(@PathVariable UUID id, @Valid @RequestBody Requests.Resolve r) {
        return orders.resolve(CurrentUser.require(), id, r.outcome(), r.note());
    }

    // ---- AI ops copilot

    @PostMapping("/copilot")
    public Map<String, Object> copilot(@Valid @RequestBody Requests.Copilot r) { return copilot.ask(r.question()); }
}
