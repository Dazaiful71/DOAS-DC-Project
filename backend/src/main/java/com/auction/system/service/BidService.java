package com.auction.system.service;

import com.auction.system.common.Money;
import com.auction.system.cluster.ClusterClock;
import com.auction.system.cluster.ClusterMetrics;
import com.auction.system.cluster.DistributedLock;
import com.auction.system.cluster.EventBus;
import com.auction.system.cluster.LamportClock;
import com.auction.system.cluster.NodeState;
import com.auction.system.cluster.TwoPhaseCommitService;
import com.auction.system.common.ApiException;
import com.auction.system.config.AppProperties;
import com.auction.system.domain.Auction;
import com.auction.system.domain.Bid;
import com.auction.system.domain.BidKind;
import com.auction.system.domain.User;
import com.auction.system.repo.AuctionRepository;
import com.auction.system.repo.BidRepository;
import com.auction.system.repo.UserRepository;
import com.auction.system.security.AuthUser;
import com.auction.system.web.dto.Views;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Placing a bid, safely under concurrency from any node:
 *  1. refuse if this node is mid-2PC closing the auction (frozen);
 *  2. take the per-auction Redis lock, which yields a monotonic fencing token;
 *  3. in one DB transaction, lock the auction row (SELECT ... FOR UPDATE), refuse a stale fence,
 *     check deadline/seller/funds, apply the proxy-bidding rules, write the bids, extend on late bids;
 *  4. after commit, release the lock and broadcast through the event bus.
 * The row lock alone guarantees correctness; the Redis lock keeps contention off the database and the
 * fence stops a holder whose lock expired from writing.
 */
@Service
@RequiredArgsConstructor
public class BidService {
    private final AuctionRepository auctions;
    private final BidRepository bids;
    private final UserRepository users;
    private final DistributedLock lock;
    private final TwoPhaseCommitService twoPc;
    private final TransactionTemplate tx;
    private final LamportClock lamport;
    private final ClusterClock clock;
    private final NodeState node;
    private final ViewMapper views;
    private final EventBus bus;
    private final NotificationService notifications;
    private final AppProperties props;
    private final FraudService fraud;
    private final ClusterMetrics metrics;

    private record Applied(Auction auction, List<Bid> placed, BidEngine.Outcome outcome, boolean extended, UUID previousLeader) {}

    public Views.BidResult placeBid(AuthUser me, UUID auctionId, BigDecimal amount, BigDecimal maxAmount, BidKind kind) {
        return measured(() -> doPlaceBid(me, auctionId, amount, maxAmount, kind));
    }

    /** Buy-now: records the purchase and ends the auction; the coordinator settles it through 2PC. */
    public Views.BidResult buyNow(AuthUser me, UUID auctionId) {
        return measured(() -> doBuyNow(me, auctionId));
    }

    private Views.BidResult measured(java.util.function.Supplier<Views.BidResult> call) {
        long t0 = System.nanoTime();
        try {
            Views.BidResult r = call.get();
            metrics.bid("accepted", r.placed().size(), System.nanoTime() - t0);
            return r;
        } catch (ApiException e) {
            metrics.bid(e.code(), 0, System.nanoTime() - t0);
            throw e;
        }
    }

    private Views.BidResult doPlaceBid(AuthUser me, UUID auctionId, BigDecimal amount, BigDecimal maxAmount, BidKind kind) {
        BigDecimal amt = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal max = maxAmount == null ? null : maxAmount.setScale(2, RoundingMode.HALF_UP);
        if (twoPc.isFrozen(auctionId)) throw ApiException.conflict("AUCTION_CLOSING", "This auction is closing right now");
        twoPc.bidStarted(auctionId);
        try {
            DistributedLock.Lease lease = lock.tryAcquire("auction:" + auctionId, 5_000, 2_500)
                    .orElseThrow(() -> ApiException.conflict("BUSY", "Lots of bids right now, please try again"));
            Applied applied;
            try {
                applied = tx.execute(st -> apply(me, auctionId, amt, max, kind, lease.fence()));
            } finally {
                lock.release(lease);
            }
            afterCommit(applied); // counts the bid for this node
            List<Views.BidView> placed = views.bids(applied.placed(), me);
            return new Views.BidResult(views.auction(applied.auction(), me), placed,
                    applied.outcome().bidderLeads(), applied.extended(), applied.outcome().message()
                    + (applied.extended() ? ". Late bid: the auction was extended." : ""));
        } finally {
            twoPc.bidFinished(auctionId);
        }
    }

    private Applied apply(AuthUser me, UUID auctionId, BigDecimal amount, BigDecimal max, BidKind kind, long fence) {
        Auction a = auctions.lockById(auctionId).orElseThrow(() -> ApiException.notFound("Auction"));
        if (fence < a.getFenceToken()) {
            throw ApiException.conflict("STALE_LOCK", "Your bid lost a race, please try again");
        }
        Instant now = clock.now();
        if (!a.isActive()) throw ApiException.conflict("NOT_ACTIVE", "This auction is not accepting bids");
        if (!now.isBefore(a.getEndTime())) throw ApiException.conflict("ENDED", "This auction has ended");
        if (now.isBefore(a.getStartTime())) throw ApiException.conflict("NOT_STARTED", "This auction hasn't started yet");
        if (a.getSellerId().equals(me.id())) throw ApiException.forbidden("You can't bid on your own listing");
        User bidder = users.findById(me.id()).orElseThrow(() -> ApiException.notFound("User"));
        if (bidder.isBanned()) throw ApiException.forbidden("This account has been suspended");

        BidEngine.State state = new BidEngine.State(a.getStartingPrice(), a.getCurrentPrice(), a.getBidCount(),
                a.getLeaderId(), a.getLeaderMax(), a.getMinIncrement());
        BidEngine.Outcome out = BidEngine.apply(state, me.id(), amount, max, kind);

        // Funds check: the bidder must be able to cover their maximum on top of everything else they lead.
        BigDecimal committed = out.bidderLeads() ? out.newLeaderMax() : (max == null ? amount : amount.max(max));
        BigDecimal available = bidder.getBalance().subtract(auctions.exposureExcluding(me.id(), auctionId));
        if (committed.compareTo(available) > 0) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "INSUFFICIENT_FUNDS",
                    "You need " + Money.inr(committed) + " available but have " + Money.inr(available.max(BigDecimal.ZERO))
                            + ". Top up your wallet to bid.");
        }

        UUID previousLeader = a.getLeaderId();
        List<Bid> placed = new ArrayList<>();
        Instant t = now;
        for (BidEngine.PlacedBid pb : out.bids()) {
            Bid b = new Bid();
            b.setAuctionId(a.getId());
            b.setBidderId(pb.bidderId());
            b.setAmount(pb.amount());
            b.setKind(pb.kind());
            b.setLamport(lamport.tick());
            b.setNodeId(node.id());
            b.setFenceToken(fence);
            b.setCreatedAt(t);
            t = t.plusMillis(1); // keep auto-bids ordered after the bid that triggered them
            placed.add(bids.save(b));
        }
        a.setCurrentPrice(out.newPrice());
        a.setLeaderId(out.newLeaderId());
        a.setLeaderMax(out.newLeaderMax());
        a.setBidCount(a.getBidCount() + placed.size());
        a.setFenceToken(fence);

        boolean extended = false;
        long window = props.auction().antiSnipeWindowSeconds();
        if (!placed.isEmpty() && Duration.between(now, a.getEndTime()).getSeconds() < window) {
            a.setEndTime(a.getEndTime().plusSeconds(props.auction().antiSnipeExtensionSeconds()));
            a.setExtensionCount(a.getExtensionCount() + 1);
            extended = true;
        }
        auctions.save(a);
        return new Applied(a, placed, out, extended, previousLeader);
    }

    private Views.BidResult doBuyNow(AuthUser me, UUID auctionId) {
        if (twoPc.isFrozen(auctionId)) throw ApiException.conflict("AUCTION_CLOSING", "This auction is closing right now");
        twoPc.bidStarted(auctionId);
        try {
            DistributedLock.Lease lease = lock.tryAcquire("auction:" + auctionId, 5_000, 2_500)
                    .orElseThrow(() -> ApiException.conflict("BUSY", "Lots of activity right now, please try again"));
            Applied applied;
            try {
                applied = tx.execute(st -> {
                    Auction a = auctions.lockById(auctionId).orElseThrow(() -> ApiException.notFound("Auction"));
                    Instant now = clock.now();
                    if (!a.isActive() || !now.isBefore(a.getEndTime())) throw ApiException.conflict("ENDED", "This auction has ended");
                    if (a.getBuyNowPrice() == null || a.getCurrentPrice().compareTo(a.getBuyNowPrice()) >= 0) {
                        throw ApiException.conflict("NO_BUY_NOW", "Buy now is no longer available for this item");
                    }
                    if (a.getSellerId().equals(me.id())) throw ApiException.forbidden("You can't buy your own listing");
                    User buyer = users.findById(me.id()).orElseThrow(() -> ApiException.notFound("User"));
                    BigDecimal available = buyer.getBalance().subtract(auctions.exposureExcluding(me.id(), auctionId));
                    if (a.getBuyNowPrice().compareTo(available) > 0) {
                        throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "INSUFFICIENT_FUNDS", "Top up your wallet to buy this item");
                    }
                    Bid b = new Bid();
                    b.setAuctionId(a.getId());
                    b.setBidderId(me.id());
                    b.setAmount(a.getBuyNowPrice());
                    b.setKind(BidKind.BUY_NOW);
                    b.setLamport(lamport.tick());
                    b.setNodeId(node.id());
                    b.setFenceToken(lease.fence());
                    b.setCreatedAt(now);
                    bids.save(b);
                    UUID prev = a.getLeaderId();
                    a.setCurrentPrice(a.getBuyNowPrice());
                    a.setLeaderId(me.id());
                    a.setLeaderMax(a.getBuyNowPrice());
                    a.setBidCount(a.getBidCount() + 1);
                    a.setReservePrice(null);
                    a.setEndTime(now);
                    a.setFenceToken(lease.fence());
                    auctions.save(a);
                    return new Applied(a, List.of(b), new BidEngine.Outcome(a.getCurrentPrice(), me.id(), a.getLeaderMax(),
                            List.of(), prev, true, "It's yours! Finalising the purchase..."), false, prev);
                });
            } finally {
                lock.release(lease);
            }
            afterCommit(applied); // counts the bid for this node
            return new Views.BidResult(views.auction(applied.auction(), me), views.bids(applied.placed(), me), true, false,
                    applied.outcome().message());
        } finally {
            twoPc.bidFinished(auctionId);
        }
    }

    private void afterCommit(Applied r) {
        node.bidServed();
        Auction a = r.auction();
        bus.publish("auction", "/topic/auctions/" + a.getId(), views.auction(a, null));
        for (Views.BidView bv : views.bids(r.placed(), null)) {
            Map<String, Object> feed = new LinkedHashMap<>();
            feed.put("type", "BID");
            feed.put("auctionId", a.getId());
            feed.put("title", a.getTitle());
            feed.put("imageUrl", AuctionService.firstImage(a));
            feed.put("bid", bv);
            bus.publish("bid", "/topic/auctions/" + a.getId() + "/bids", bv);
            bus.publish("feed", "/topic/feed", feed);
        }
        UUID outbid = r.outcome().outbidUserId();
        if (outbid != null && !outbid.equals(r.outcome().newLeaderId())) {
            notifications.notify(outbid, "OUTBID", "You've been outbid",
                    "\"" + a.getTitle() + "\" is now at " + Money.inr(a.getCurrentPrice()) + ". Bid again to stay in.",
                    "/auctions/" + a.getId());
        }
        if (!r.placed().isEmpty()) {
            notifications.notify(a.getSellerId(), "NEW_BID", "New bid on your listing",
                    "\"" + a.getTitle() + "\" is now at " + Money.inr(a.getCurrentPrice()), "/auctions/" + a.getId());
            fraud.onBidsPlaced(a, r.placed());
        }
    }

    /** All bids in the order they took effect: by fencing token (one per lock holder), then by time. */
    public List<Views.BidView> replay(UUID auctionId, AuthUser viewer) {
        List<Bid> all = new ArrayList<>(bids.findByAuctionIdOrderByCreatedAtAsc(auctionId));
        all.sort(java.util.Comparator.comparingLong(Bid::getFenceToken).thenComparing(Bid::getCreatedAt));
        return views.bids(all.size() > 5000 ? all.subList(all.size() - 5000, all.size()) : all, viewer);
    }

    public List<Views.BidView> history(UUID auctionId, AuthUser viewer, int limit) {
        return views.bids(bids.findByAuctionIdOrderByCreatedAtDescAmountDesc(auctionId, PageRequest.of(0, Math.min(limit, 200))), viewer);
    }
}
