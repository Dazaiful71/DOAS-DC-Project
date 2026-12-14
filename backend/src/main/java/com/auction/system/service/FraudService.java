package com.auction.system.service;

import com.auction.system.ai.AiSchemas;
import com.auction.system.ai.GeminiClient;
import com.auction.system.cluster.ElectionService;
import com.auction.system.common.ApiException;
import com.auction.system.domain.Auction;
import com.auction.system.domain.Bid;
import com.auction.system.domain.FlagStatus;
import com.auction.system.domain.FraudFlag;
import com.auction.system.domain.User;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.FraudFlagRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.web.dto.Views;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Rule-based trust & safety scoring, explained on demand by Gemini.
 *  - SHILL: a bidder keeps bidding on one seller's auctions but almost never wins (price pumping),
 *           made much worse when bidder and seller signed up from the same IP.
 *  - SAME_IP: bidder and seller share a registration or login IP.
 *  - BURST:  an account placing bids at bot-like speed.
 */
@Slf4j
@Service
public class FraudService {
    private final BidRepository bids;
    private final UserRepository users;
    private final FraudFlagRepository flags;
    private final GeminiClient gemini;
    private final ViewMapper views;
    private final ElectionService election;

    public FraudService(BidRepository bids, UserRepository users, FraudFlagRepository flags, GeminiClient gemini,
                        ViewMapper views, @Lazy ElectionService election) {
        this.bids = bids;
        this.users = users;
        this.flags = flags;
        this.gemini = gemini;
        this.views = views;
        this.election = election;
    }

    @Async
    public void onBidsPlaced(Auction a, List<Bid> placed) {
        try {
            User seller = users.findById(a.getSellerId()).orElse(null);
            if (seller == null) return;
            Set<UUID> bidders = new HashSet<>();
            placed.forEach(b -> bidders.add(b.getBidderId()));
            for (UUID id : bidders) {
                User bidder = users.findById(id).orElse(null);
                if (bidder == null) continue;
                if (sharesIp(bidder, seller)) {
                    upsert("SAME_IP", bidder.getId(), seller.getId(), a.getId(), 55,
                            List.of("Bidder and seller share an IP address (" + mask(firstShared(bidder, seller)) + ")",
                                    "Bid placed on \"" + a.getTitle() + "\""));
                }
            }
        } catch (Exception e) {
            log.debug("fraud check skipped: {}", e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void scheduledSweep() {
        if (election.isLeaderWithLease()) sweep();
    }

    /** Full scan; the coordinator runs it every minute and admins can trigger it on demand. */
    public void sweep() {
        List<Object[]> rows = bids.bidderSellerStats();
        // How many distinct auctions each bidder has joined across all sellers. A shill's bids cluster on one seller;
        // an ordinary buyer's spread across the marketplace.
        Map<UUID, Long> joinedOverall = new HashMap<>();
        for (Object[] row : rows) joinedOverall.merge((UUID) row[0], ((Number) row[2]).longValue(), Long::sum);

        Set<String> stillSuspicious = new HashSet<>();
        for (Object[] row : rows) {
            UUID bidder = (UUID) row[0];
            UUID seller = (UUID) row[1];
            long auctions = ((Number) row[2]).longValue();
            long wins = ((Number) row[3]).longValue();
            long total = ((Number) row[4]).longValue();
            if (bidder.equals(seller) || auctions < 3) continue;
            double winRate = wins / (double) auctions;
            double concentration = auctions / (double) joinedOverall.getOrDefault(bidder, auctions);
            if (winRate > 0.25 || concentration < 0.5) continue;

            int score = (int) Math.round(30 + concentration * 30 + Math.min(20, auctions * 3));
            List<String> reasons = new ArrayList<>();
            reasons.add("Bid on " + auctions + " of this seller's auctions (" + total + " bids) but won only " + wins);
            reasons.add(Math.round(concentration * 100) + "% of the auctions this account bids on belong to this one seller");
            User b = users.findById(bidder).orElse(null);
            User s = users.findById(seller).orElse(null);
            if (b != null && s != null && sharesIp(b, s)) {
                score += 25;
                reasons.add("Bidder and seller share an IP address");
            }
            score = Math.min(99, score);
            if (score >= 55) {
                upsert("SHILL", bidder, seller, null, score, reasons);
                stillSuspicious.add(bidder + ":" + seller);
            }
        }
        // Withdraw automatic shill flags that no longer meet the bar and that nobody has reviewed yet.
        for (FraudFlag f : flags.findAllByOrderByUpdatedAtDesc()) {
            if ("SHILL".equals(f.getKind()) && f.getStatus() == FlagStatus.OPEN && f.getAiExplanation() == null
                    && !stillSuspicious.contains(f.getUserId() + ":" + f.getSellerId())) {
                flags.delete(f);
            }
        }
        for (Object[] row : bids.burstBidders(Instant.now().minus(Duration.ofMinutes(5)), 30)) {
            UUID bidder = (UUID) row[0];
            long n = ((Number) row[1]).longValue();
            upsert("BURST", bidder, null, null, (int) Math.min(90, 30 + n),
                    List.of(n + " bids in the last 5 minutes, faster than a person typically bids"));
        }
    }

    private synchronized void upsert(String kind, UUID userId, UUID sellerId, UUID auctionId, int score, List<String> reasons) {
        FraudFlag f = flags.findByKindAndUserIdAndSellerId(kind, userId, sellerId).orElseGet(FraudFlag::new);
        if (f.getStatus() == FlagStatus.DISMISSED && f.getScore() >= score) return;
        boolean changed = f.getId() == null || f.getScore() != score || !Objects.equals(f.getReasons(), reasons);
        if (!changed) return;
        f.setKind(kind);
        f.setUserId(userId);
        f.setSellerId(sellerId);
        if (auctionId != null) f.setAuctionId(auctionId);
        f.setScore(score);
        f.setReasons(new ArrayList<>(reasons));
        if (f.getStatus() == null) f.setStatus(FlagStatus.OPEN);
        f.setUpdatedAt(Instant.now());
        flags.save(f);
    }

    public List<Views.FraudFlagView> list() {
        List<FraudFlag> all = flags.findAllByOrderByUpdatedAtDesc();
        Set<UUID> ids = new HashSet<>();
        all.forEach(f -> { ids.add(f.getUserId()); ids.add(f.getSellerId()); });
        Map<UUID, Views.UserSummary> people = views.summaries(ids);
        return all.stream().sorted((x, y) -> {
                    int s = Boolean.compare(y.getStatus() == FlagStatus.OPEN, x.getStatus() == FlagStatus.OPEN);
                    return s != 0 ? s : Integer.compare(y.getScore(), x.getScore());
                })
                .map(f -> view(f, people)).toList();
    }

    public Views.FraudFlagView setStatus(UUID id, FlagStatus status) {
        FraudFlag f = flags.findById(id).orElseThrow(() -> ApiException.notFound("Flag"));
        f.setStatus(status);
        f.setUpdatedAt(Instant.now());
        flags.save(f);
        if (status == FlagStatus.CONFIRMED && f.getUserId() != null) {
            users.findById(f.getUserId()).ifPresent(u -> { u.setBanned(true); users.save(u); });
        }
        return view(f, views.summaries(java.util.Arrays.asList(f.getUserId(), f.getSellerId())));
    }

    public Views.FraudFlagView explain(UUID id) {
        FraudFlag f = flags.findById(id).orElseThrow(() -> ApiException.notFound("Flag"));
        User u = f.getUserId() == null ? null : users.findById(f.getUserId()).orElse(null);
        User s = f.getSellerId() == null ? null : users.findById(f.getSellerId()).orElse(null);
        String facts = "Flag type: " + f.getKind() + "\nRule score: " + f.getScore() + "/100\nSignals:\n- "
                + String.join("\n- ", f.getReasons())
                + (u == null ? "" : "\nFlagged account: @" + u.getUsername() + ", joined " + u.getCreatedAt()
                + ", total bids " + bids.countByBidderId(u.getId()))
                + (s == null ? "" : "\nRelated seller: @" + s.getUsername() + ", rating " + s.getRatingAvg() + " from " + s.getRatingCount());
        String explanation = gemini.json(
                        "You are a trust & safety analyst at an online auction marketplace. Explain the risk behind an automated "
                        + "fraud flag for an admin. Be factual, use only the signals given, and note innocent explanations when plausible.",
                        List.of(gemini.text(facts)), AiSchemas.FRAUD, 0.2)
                .map(j -> j.path("riskLevel").asText() + " risk. " + j.path("summary").asText()
                        + " Recommended: " + j.path("recommendedAction").asText())
                .orElseGet(() -> (f.getScore() >= 70 ? "HIGH" : f.getScore() >= 45 ? "MEDIUM" : "LOW") + " risk (rule-based). "
                        + String.join(". ", f.getReasons()) + ". Review the account's bid history before acting.");
        f.setAiExplanation(explanation);
        flags.save(f);
        return view(f, views.summaries(java.util.Arrays.asList(f.getUserId(), f.getSellerId())));
    }

    private Views.FraudFlagView view(FraudFlag f, Map<UUID, Views.UserSummary> people) {
        return new Views.FraudFlagView(f.getId(), f.getKind(), f.getScore(), f.getReasons(), f.getStatus().name(),
                f.getAiExplanation(), people.get(f.getUserId()), people.get(f.getSellerId()), f.getAuctionId(), f.getUpdatedAt());
    }

    private static boolean sharesIp(User a, User b) { return firstShared(a, b) != null; }

    private static String firstShared(User a, User b) {
        Set<String> x = new HashSet<>();
        if (a.getRegisterIp() != null) x.add(a.getRegisterIp());
        if (a.getLastLoginIp() != null) x.add(a.getLastLoginIp());
        for (String ip : new String[]{b.getRegisterIp(), b.getLastLoginIp()}) {
            if (ip != null && x.contains(ip) && isPublic(ip)) return ip;
        }
        return null;
    }

    /** Private, loopback and docker-gateway addresses are shared by everyone behind the same proxy: ignore them. */
    static boolean isPublic(String ip) {
        if (ip.equals("seed") || ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.")
                || ip.equals("::1") || ip.startsWith("0:0:0:0:0:0:0:1") || ip.startsWith("fc") || ip.startsWith("fd")) return false;
        if (ip.startsWith("172.")) {
            try {
                int second = Integer.parseInt(ip.split("\\.")[1]);
                if (second >= 16 && second <= 31) return false;
            } catch (Exception ignored) { }
        }
        return true;
    }

    private static String mask(String ip) {
        if (ip == null) return "";
        int i = ip.lastIndexOf('.');
        return i > 0 ? ip.substring(0, i) + ".x" : ip;
    }
}
