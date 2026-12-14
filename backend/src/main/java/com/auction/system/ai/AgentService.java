package com.auction.system.ai;

import com.auction.system.common.Money;
import com.auction.system.cluster.ClusterClock;
import com.auction.system.cluster.ElectionService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.AgentLog;
import com.auction.system.domain.AgentStatus;
import com.auction.system.domain.Auction;
import com.auction.system.domain.AuctionStatus;
import com.auction.system.domain.BidAgent;
import com.auction.system.domain.BidKind;
import com.auction.system.domain.User;
import com.auction.system.repo.AgentLogRepository;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidAgentRepository;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.service.BidEngine;
import com.auction.system.service.BidService;
import com.auction.system.service.NotificationService;
import com.auction.system.web.dto.Views;
import com.fasterxml.jackson.databind.node.ArrayNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static com.auction.system.ai.Schemas.fn;
import static com.auction.system.ai.Schemas.list;
import static com.auction.system.ai.Schemas.num;
import static com.auction.system.ai.Schemas.obj;
import static com.auction.system.ai.Schemas.str;

/**
 * Autonomous bidding agents. A user gives a budget and a strategy in plain words ("only bid in the last
 * few minutes", "go up slowly", "win at any price under budget"). On the coordinator node a scheduler
 * wakes each agent that is not currently winning; Gemini decides with tools (place_bid / wait) and the
 * code enforces hard guardrails: never above budget, never below the minimum, never on your own item.
 * Running only on the lease-holding leader means exactly one node drives agents at any time.
 */
@Slf4j
@Service
public class AgentService {
    private static final ArrayNode TOOLS = list(
            fn("place_bid", "Place a bid on the auction now.", obj(
                    "amount", num("bid amount in INR; must be >= minimum next bid and <= remaining budget"),
                    "reasoning", str("one sentence on why this amount and why now"))),
            fn("wait", "Do not bid this round; check again later.", obj(
                    "reasoning", str("one sentence on why waiting is better right now"))));

    private final BidAgentRepository agents;
    private final AgentLogRepository logs;
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final UserRepository users;
    private final BidService bidService;
    private final NotificationService notifications;
    private final GeminiClient gemini;
    private final ClusterClock clock;
    private final ElectionService election;

    public AgentService(BidAgentRepository agents, AgentLogRepository logs, AuctionRepository auctions, BidRepository bids,
                        UserRepository users, BidService bidService, NotificationService notifications, GeminiClient gemini,
                        ClusterClock clock, @Lazy ElectionService election) {
        this.agents = agents;
        this.logs = logs;
        this.auctions = auctions;
        this.bids = bids;
        this.users = users;
        this.bidService = bidService;
        this.notifications = notifications;
        this.gemini = gemini;
        this.clock = clock;
        this.election = election;
    }

    // ------------------------------------------------------------------ user API

    public Views.AgentView create(AuthUser me, UUID auctionId, BigDecimal budget, String strategy) {
        Auction a = auctions.findById(auctionId).orElseThrow(() -> ApiException.notFound("Auction"));
        if (!a.isActive()) throw ApiException.conflict("NOT_ACTIVE", "This auction is not active");
        if (a.getSellerId().equals(me.id())) throw ApiException.forbidden("You can't run an agent on your own listing");
        if (budget.compareTo(a.getCurrentPrice()) <= 0 && a.getBidCount() > 0) {
            throw ApiException.badRequest("LOW_BUDGET", "Budget must be above the current price");
        }
        BidAgent ag = agents.findByUserIdAndAuctionId(me.id(), auctionId).orElseGet(BidAgent::new);
        ag.setUserId(me.id());
        ag.setAuctionId(auctionId);
        ag.setMaxBudget(budget.setScale(2, RoundingMode.HALF_UP));
        ag.setStrategy(strategy.trim());
        ag.setStatus(AgentStatus.ACTIVE);
        agents.save(ag);
        log(ag, "CREATED", null, "Agent armed with a budget of " + Money.inr(ag.getMaxBudget()) + ": \"" + ag.getStrategy() + "\"", "system");
        return view(ag, a);
    }

    public Views.AgentView setStatus(AuthUser me, UUID agentId, AgentStatus status) {
        BidAgent ag = agents.findById(agentId).filter(x -> x.getUserId().equals(me.id())).orElseThrow(() -> ApiException.notFound("Agent"));
        if (ag.getStatus() != AgentStatus.ACTIVE && ag.getStatus() != AgentStatus.PAUSED) {
            throw ApiException.conflict("FINISHED", "This agent has finished");
        }
        ag.setStatus(status);
        agents.save(ag);
        log(ag, status.name(), null, status == AgentStatus.PAUSED ? "Paused by owner" : status == AgentStatus.ACTIVE ? "Resumed by owner" : "Stopped by owner", "system");
        return view(ag, auctions.findById(ag.getAuctionId()).orElse(null));
    }

    public List<Views.AgentView> mine(AuthUser me) {
        return agents.findByUserIdOrderByCreatedAtDesc(me.id()).stream()
                .map(ag -> view(ag, auctions.findById(ag.getAuctionId()).orElse(null))).toList();
    }

    public Views.AgentView forAuction(AuthUser me, UUID auctionId) {
        return agents.findByUserIdAndAuctionId(me.id(), auctionId)
                .map(ag -> view(ag, auctions.findById(auctionId).orElse(null))).orElse(null);
    }

    // ------------------------------------------------------------------ scheduler (leader only)

    @Scheduled(fixedDelayString = "${app.ai.agent-interval-ms}", initialDelay = 20_000)
    public void tick() {
        if (!election.isLeaderWithLease()) return;
        for (BidAgent ag : agents.findByStatus(AgentStatus.ACTIVE)) {
            try {
                step(ag);
            } catch (Exception e) {
                log.warn("Agent {} step failed: {}", ag.getId(), e.getMessage());
            }
        }
    }

    /** Last time an agent chose to wait, and the bid count it saw. Leader-local; a failover costs one extra call. */
    record Waited(int bidCount, long atMillis) {}
    private final Map<UUID, Waited> waited = new ConcurrentHashMap<>();
    static final long RECHECK_MS = 5 * 60_000L;
    static final long ENDGAME_SECONDS = 5 * 60;

    /** Ask the model again only when something changed, in the endgame, or after a quiet five minutes. */
    static boolean worthAsking(Waited w, int bidCount, long secondsLeft, long nowMillis) {
        if (w == null || secondsLeft <= ENDGAME_SECONDS || w.bidCount() != bidCount) return true;
        return nowMillis - w.atMillis() >= RECHECK_MS;
    }

    void step(BidAgent ag) {
        Auction a = auctions.findById(ag.getAuctionId()).orElse(null);
        if (a == null || a.getStatus() != AuctionStatus.ACTIVE) {
            if (a != null && a.getStatus() == AuctionStatus.SOLD) finish(ag, ag.getUserId().equals(a.getWinnerId()) ? AgentStatus.WON : AgentStatus.LOST, "Auction ended");
            else finish(ag, AgentStatus.STOPPED, "Auction is no longer active");
            return;
        }
        if (ag.getUserId().equals(a.getLeaderId())) return; // winning: nothing to do
        BidEngine.State st = new BidEngine.State(a.getStartingPrice(), a.getCurrentPrice(), a.getBidCount(), a.getLeaderId(),
                a.getLeaderMax(), a.getMinIncrement());
        BigDecimal min = BidEngine.minNextBid(st);
        if (min.compareTo(ag.getMaxBudget()) > 0) {
            finish(ag, AgentStatus.OUTBUDGETED, "Price passed the budget (next bid would be " + Money.inr(min) + ")");
            notifications.notify(ag.getUserId(), "AGENT", "Your bidding agent stood down",
                    "\"" + a.getTitle() + "\" went past your budget of " + Money.inr(ag.getMaxBudget()), "/auctions/" + a.getId());
            return;
        }
        long secondsLeft = Duration.between(clock.now(), a.getEndTime()).getSeconds();
        if (secondsLeft <= 2) return;
        if (!worthAsking(waited.get(ag.getId()), a.getBidCount(), secondsLeft, System.currentTimeMillis())) return;

        AtomicReference<BigDecimal> chosen = new AtomicReference<>();
        AtomicReference<String> why = new AtomicReference<>();
        String provider;
        String prompt = situation(ag, a, min, secondsLeft);
        var run = gemini.runTools(
                "You are an autonomous bidding agent acting for one user on an online auction. Follow the user's strategy "
                + "faithfully, protect their budget, and avoid needless price escalation. Call exactly one tool.",
                prompt, TOOLS, (name, args) -> {
                    if (name.equals("place_bid")) {
                        chosen.set(args.path("amount").decimalValue());
                        why.set(args.path("reasoning").asText());
                        return gemini.mapper().createObjectNode().put("status", "accepted for validation");
                    }
                    why.set(args.path("reasoning").asText("Waiting"));
                    return gemini.mapper().createObjectNode().put("status", "ok");
                }, 2);
        if (run.isPresent() && !run.get().calls().isEmpty()) {
            provider = "gemini";
        } else {
            provider = "rules";
            decideByRules(ag, min, secondsLeft, chosen, why);
        }

        if (chosen.get() == null) {
            waited.put(ag.getId(), new Waited(a.getBidCount(), System.currentTimeMillis()));
            // Only log waits occasionally so the log stays readable.
            if (ag.getLastActionAt() == null || Duration.between(ag.getLastActionAt(), Instant.now()).toMinutes() >= 10) {
                log(ag, "WAIT", null, why.get(), provider);
                ag.setLastActionAt(Instant.now());
                agents.save(ag);
            }
            return;
        }
        waited.remove(ag.getId());
        BigDecimal amount = chosen.get().setScale(2, RoundingMode.HALF_UP).max(min).min(ag.getMaxBudget());
        User owner = users.findById(ag.getUserId()).orElseThrow();
        try {
            var result = bidService.placeBid(new AuthUser(owner.getId(), owner.getUsername(), owner.getRole()), a.getId(), amount, null, BidKind.AGENT);
            log(ag, "BID", amount, why.get() + (result.leading() ? " - now leading." : " - outbid by a proxy maximum."), provider);
        } catch (ApiException e) {
            log(ag, "BID_REJECTED", amount, e.getMessage(), provider);
            if ("INSUFFICIENT_FUNDS".equals(e.code())) finish(ag, AgentStatus.PAUSED, "Paused: wallet balance too low");
        }
        ag.setLastActionAt(Instant.now());
        agents.save(ag);
    }

    private String situation(BidAgent ag, Auction a, BigDecimal min, long secondsLeft) {
        StringBuilder sb = new StringBuilder();
        sb.append("Item: ").append(a.getTitle()).append(" (").append(a.getCategory().label()).append(", ").append(a.getCondition()).append(")\n");
        sb.append("Current price: INR ").append(a.getCurrentPrice().toPlainString()).append("\n");
        sb.append("Minimum next bid: INR ").append(min.toPlainString()).append("\n");
        sb.append("Your remaining budget (hard cap): INR ").append(ag.getMaxBudget().toPlainString()).append("\n");
        sb.append("Time left: ").append(human(secondsLeft)).append(" (anti-sniping extends the end by 2 minutes for bids in the last 2 minutes)\n");
        sb.append("Bids so far: ").append(a.getBidCount()).append(", watchers: ").append(a.getWatchCount()).append("\n");
        sb.append("Recent bids (newest first): ");
        bids.findByAuctionIdOrderByCreatedAtDescAmountDesc(a.getId(), PageRequest.of(0, 6))
                .forEach(b -> sb.append("INR ").append(b.getAmount().toPlainString()).append(" ").append(b.getKind()).append("; "));
        sb.append("\nUser's strategy: \"").append(ag.getStrategy()).append("\"\n");
        sb.append("You are currently NOT the highest bidder. You will be asked again whenever the price changes, every 10 seconds in the last 5 minutes, and at least every 5 minutes before that.");
        return sb.toString();
    }

    static void decideByRules(BidAgent ag, BigDecimal min, long secondsLeft, AtomicReference<BigDecimal> chosen, AtomicReference<String> why) {
        String s = ag.getStrategy().toLowerCase(Locale.ROOT);
        boolean snipe = s.contains("last") || s.contains("snipe") || s.contains("end") || s.contains("late");
        if (snipe && secondsLeft > 180) {
            why.set("Strategy says bid late; " + human(secondsLeft) + " left");
            return;
        }
        chosen.set(min);
        why.set(snipe ? "Closing window reached, bidding the minimum" : "Outbid, so raising by the minimum increment");
    }

    private void finish(BidAgent ag, AgentStatus status, String reason) {
        waited.remove(ag.getId());
        ag.setStatus(status);
        ag.setLastActionAt(Instant.now());
        agents.save(ag);
        log(ag, status.name(), null, reason, "system");
    }

    private void log(BidAgent ag, String action, BigDecimal amount, String reasoning, String provider) {
        AgentLog l = new AgentLog();
        l.setAgentId(ag.getId());
        l.setAction(action);
        l.setAmount(amount);
        l.setReasoning(reasoning == null ? "" : reasoning.length() > 900 ? reasoning.substring(0, 900) : reasoning);
        l.setProvider(provider);
        logs.save(l);
    }

    private Views.AgentView view(BidAgent ag, Auction a) {
        return new Views.AgentView(ag.getId(), ag.getAuctionId(), a == null ? "" : a.getTitle(), ag.getMaxBudget(), ag.getStrategy(),
                ag.getStatus().name(), ag.getLastActionAt(), ag.getCreatedAt(),
                logs.findByAgentIdOrderByIdDesc(ag.getId(), PageRequest.of(0, 30)).stream()
                        .map(l -> new Views.AgentLogView(l.getAction(), l.getAmount(), l.getReasoning(), l.getProvider(), l.getCreatedAt()))
                        .toList());
    }

    static String human(long seconds) {
        if (seconds < 120) return seconds + "s";
        if (seconds < 7200) return (seconds / 60) + " min";
        if (seconds < 172800) return (seconds / 3600) + " h";
        return (seconds / 86400) + " days";
    }
}
